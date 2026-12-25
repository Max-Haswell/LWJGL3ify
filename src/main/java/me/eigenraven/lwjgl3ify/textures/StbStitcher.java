package me.eigenraven.lwjgl3ify.textures;

import net.minecraft.client.renderer.StitcherException;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.util.MathHelper;

import org.apache.commons.lang3.tuple.Pair;
import org.lwjgl.stb.STBRPContext;
import org.lwjgl.stb.STBRPNode;
import org.lwjgl.stb.STBRPRect;
import org.lwjgl.stb.STBRectPack;

import cpw.mods.fml.common.ProgressManager;
import me.eigenraven.lwjgl3ify.Lwjgl3ify;
import me.eigenraven.lwjgl3ify.api.Lwjgl3Aware;
import me.eigenraven.lwjgl3ify.rfb.StartupProfiler;

@Lwjgl3Aware
@SuppressWarnings("deprecation")
public class StbStitcher {

    // Returns size
    public static Pair<Integer, Integer> packRects(Stitcher.Holder[] holders) {
        return packRects(holders, 65536, 65536);
    }

    // Returns size, respecting the stitcher/GPU maximum atlas dimensions
    public static Pair<Integer, Integer> packRects(Stitcher.Holder[] holders, int maxAtlasWidth, int maxAtlasHeight) {
        final long startNanos = StartupProfiler.isEnabled() ? System.nanoTime() : 0L;
        final int limitW = maxAtlasWidth > 0 ? Math.min(maxAtlasWidth, 65536) : 65536;
        final int limitH = maxAtlasHeight > 0 ? Math.min(maxAtlasHeight, 65536) : 65536;
        if (holders == null || holders.length == 0) {
            return Pair.of(Math.min(16, limitW), Math.min(16, limitH));
        }
        ProgressManager.ProgressBar bar = ProgressManager.push("Stitch setup", (holders.length + 99) / 100);
        int holderSize = holders.length;
        boolean popped = false;

        // Allocate memory for the rectangles and the context
        try (STBRPRect.Buffer rectBuf = STBRPRect.malloc(holderSize); STBRPContext ctx = STBRPContext.malloc();) {
            final long rectsBase = rectBuf.address();
            final int rectStride = STBRPRect.SIZEOF;

            // Initialize the rectangles that we'll be using in the calculation
            // While that's happening, sum up the area needed to fit all of the images
            long sqSize = 0L;
            int maxW = 16, maxH = 16;
            Stitcher.Holder widestHolder = holders[0];
            Stitcher.Holder tallestHolder = holders[0];
            for (int j = 0; j < holderSize; ++j) {
                Stitcher.Holder holder = holders[j];
                if ((j % 100) == 0 && bar.getStep() < bar.getSteps()) {
                    bar.step(
                        holder.getAtlasSprite()
                            .getIconName());
                }

                int width = holder.getWidth();
                int height = holder.getHeight();

                // The ID here is just the array index, for easy lookup later
                final long rectAddr = rectsBase + (long) j * rectStride;
                STBRPRect.nid(rectAddr, j);
                STBRPRect.nw(rectAddr, width);
                STBRPRect.nh(rectAddr, height);
                STBRPRect.nx(rectAddr, 0);
                STBRPRect.ny(rectAddr, 0);
                STBRPRect.nwas_packed(rectAddr, 0);

                sqSize += (long) width * (long) height;
                if (width > maxW) {
                    maxW = width;
                    widestHolder = holder;
                }
                if (height > maxH) {
                    maxH = height;
                    tallestHolder = holder;
                }
            }

            if (maxW > limitW) {
                throw new StitcherException(
                    widestHolder,
                    String.format(
                        "Unable to fit: %s, size: %dx%d, atlas: %dx%d, atlasMax: %dx%d - Maybe try a lower resolution resourcepack?",
                        widestHolder.getAtlasSprite()
                            .getIconName(),
                        widestHolder.getAtlasSprite()
                            .getIconWidth(),
                        widestHolder.getAtlasSprite()
                            .getIconHeight(),
                        limitW,
                        limitH,
                        limitW,
                        limitH));
            }
            if (maxH > limitH) {
                throw new StitcherException(
                    tallestHolder,
                    String.format(
                        "Unable to fit: %s, size: %dx%d, atlas: %dx%d, atlasMax: %dx%d - Maybe try a lower resolution resourcepack?",
                        tallestHolder.getAtlasSprite()
                            .getIconName(),
                        tallestHolder.getAtlasSprite()
                            .getIconWidth(),
                        tallestHolder.getAtlasSprite()
                            .getIconHeight(),
                        limitW,
                        limitH,
                        limitW,
                        limitH));
            }

            maxW = MathHelper.roundUpToPowerOfTwo(maxW);
            maxH = MathHelper.roundUpToPowerOfTwo(maxH);
            long paddedSqSize = sqSize + (sqSize >>> 3);
            long sideEst = (long) Math.ceil(Math.sqrt((double) paddedSqSize));
            int guessedSqSide = MathHelper.roundUpToPowerOfTwo((int) Math.min(65536L, Math.max(16L, sideEst)));
            int atlasWidth = Math.max(maxW, Math.min(Math.max(guessedSqSide, maxW), limitW));
            int atlasHeight = Math.max(maxH, Math.min(Math.max(guessedSqSide, maxH), limitH));

            // Internal node structure needed for STB (reused across atlas growth retries)
            boolean doubleX = true;
            int nodesCapacity = atlasWidth + 32;
            STBRPNode.Buffer nodes = STBRPNode.malloc(nodesCapacity);
            try {
                while (true) {
                    final int requiredNodes = atlasWidth + 32;
                    if (requiredNodes > nodesCapacity) {
                        nodes.free();
                        nodes = STBRPNode.malloc(requiredNodes);
                        nodesCapacity = requiredNodes;
                    }
                    // Initialize the rect packer
                    STBRectPack.stbrp_init_target(ctx, atlasWidth, atlasHeight, nodes);

                    // Perform rectangle packing
                    if (STBRectPack.stbrp_pack_rects(ctx, rectBuf) == 0) {
                        // Not everything was packed; grow within GPU/Stitcher limits
                        if (doubleX && atlasWidth < limitW) {
                            atlasWidth = (int) Math.min((long) limitW, Math.max((long) atlasWidth + 1L, (long) atlasWidth * 2L));
                            doubleX = false;
                            continue;
                        } else if (atlasHeight < limitH) {
                            atlasHeight = (int) Math.min((long) limitH, Math.max((long) atlasHeight + 1L, (long) atlasHeight * 2L));
                            doubleX = true;
                            continue;
                        } else if (atlasWidth < limitW) {
                            atlasWidth = (int) Math.min((long) limitW, Math.max((long) atlasWidth + 1L, (long) atlasWidth * 2L));
                            continue;
                        } else if (atlasWidth < limitW || atlasHeight < limitH) {
                            atlasWidth = limitW;
                            atlasHeight = limitH;
                            continue;
                        }
                        break;
                    }

                    for (int i = 0; i < holderSize; i++) {
                        final long rectAddr = rectsBase + (long) i * rectStride;
                        final int rectId = STBRPRect.nid(rectAddr);
                        Stitcher.Holder holder = holders[rectId];

                        // Ensure that everything is properly packed!
                        if (STBRPRect.nwas_packed(rectAddr) == 0) {
                            throw new StitcherException(
                                holder,
                                String.format(
                                    "Unable to fit: %s, size: %dx%d, atlas: %dx%d, atlasMax: %dx%d - Maybe try a lower resolution resourcepack?",
                                    holder.getAtlasSprite()
                                        .getIconName(),
                                    holder.getAtlasSprite()
                                        .getIconWidth(),
                                    holder.getAtlasSprite()
                                        .getIconHeight(),
                                    atlasWidth,
                                    atlasHeight,
                                    limitW,
                                    limitH));
                        }

                        // Initialize the sprite now with the position and size that we've calculated so far

                        // texture should not be rotated, so use false
                        holder.getAtlasSprite()
                            .initSprite(atlasWidth, atlasHeight, STBRPRect.nx(rectAddr), STBRPRect.ny(rectAddr), false);
                    }

                    // Safeguard in case our calculation was off
                    while (bar.getStep() < bar.getSteps()) {
                        Lwjgl3ify.LOG.warn("Progressbar calculation was off");
                        bar.step("noop");
                    }

                    ProgressManager.pop(bar);
                    popped = true;

                    if (startNanos != 0L) {
                        StartupProfiler.recordTextureStitch(holderSize, System.nanoTime() - startNanos);
                    }

                    return Pair.of(atlasWidth, atlasHeight);
                }
            } finally {
                nodes.free();
            }
            Stitcher.Holder failedHolder = holders[0];
            for (int i = 0; i < holderSize; i++) {
                final long rectAddr = rectsBase + (long) i * rectStride;
                if (STBRPRect.nwas_packed(rectAddr) == 0) {
                    failedHolder = holders[STBRPRect.nid(rectAddr)];
                    break;
                }
            }
            throw new StitcherException(
                failedHolder,
                String.format(
                    "Unable to fit: %s, size: %dx%d, atlas: %dx%d, atlasMax: %dx%d - Maybe try a lower resolution resourcepack?",
                    failedHolder.getAtlasSprite()
                        .getIconName(),
                    failedHolder.getAtlasSprite()
                        .getIconWidth(),
                    failedHolder.getAtlasSprite()
                        .getIconHeight(),
                    atlasWidth,
                    atlasHeight,
                    limitW,
                    limitH));
        } finally {
            if (!popped) {
                ProgressManager.pop(bar);
            }
        }
    }
}
