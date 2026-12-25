package me.eigenraven.lwjgl3ify.rfb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.gtnewhorizons.retrofuturabootstrap.api.RetroFuturaBootstrap;

public class EarlyConfig {

    public static final String[] DEFAULT_EXTENSIBLE_ENUMS = new String[] {
        // From EnumHelper
        "net.minecraft.item.EnumAction", "net.minecraft.item.ItemArmor$ArmorMaterial",
        "net.minecraft.entity.item.EntityPainting$EnumArt", "net.minecraft.entity.EnumCreatureAttribute",
        "net.minecraft.entity.EnumCreatureType",
        "net.minecraft.world.gen.structure.StructureStrongholdPieces$Stronghold$Door",
        "net.minecraft.enchantment.EnumEnchantmentType", "net.minecraft.entity.Entity$EnumEntitySize",
        "net.minecraft.block.BlockPressurePlate$Sensitivity",
        "net.minecraft.util.MovingObjectPosition$MovingObjectType", "net.minecraft.world.EnumSkyBlock",
        "net.minecraft.entity.player.EntityPlayer$EnumStatus", "net.minecraft.item.Item$ToolMaterial",
        "net.minecraft.item.EnumRarity",
        //
        "net.minecraftforge.event.terraingen.PopulateChunkEvent$Populate$EventType",
        "net.minecraftforge.event.terraingen.InitMapGenEvent$EventType",
        "net.minecraftforge.event.terraingen.OreGenEvent$GenerateMinable$EventType",
        "net.minecraftforge.event.terraingen.DecorateBiomeEvent$Decorate$EventType",
        "net.minecraftforge.common.BiomeDictionary$Type",
        // From GTNH crashes
        "vswe.stevesfactory.Localization", "vswe.stevesfactory.blocks.ClusterMethodRegistration",
        "vswe.stevesfactory.blocks.ConnectionBlockType", "vswe.stevesfactory.components.ComponentType",
        "vswe.stevesfactory.components.ConnectionSet", "vswe.stevesfactory.components.ConnectionOption",
        "ic2.core.init.InternalName", "gregtech.api.enums.Element", "gregtech.api.enums.OrePrefixes",
        "net.minecraft.client.audio.MusicTicker$MusicType", "org.bukkit.Material",
        "buildcraft.api.transport.IPipeTile$PipeType", "thaumcraft.common.entities.golems.EnumGolemType",
        // Non-GTNH Mods Compat
        // The Lord of the Rings Mod: Legacy
        "net.minecraft.event.HoverEvent$Action",
        // LotR Addons
        "lotr.common.fac.LOTRFaction", "lotr.common.quest.LOTRMiniQuestFactory", "lotr.common.world.map.LOTRWaypoint",
        "lotr.common.world.map.LOTRWaypoint$Region", "lotr.common.world.spawning.LOTRInvasions",
        "lotr.common.LOTRShields", "lotr.common.LOTRDimension$DimensionRegion",
        "lotr.common.item.LOTRItemBanner$BannerType", "lotr.common.LOTRAchievement$Category",
        "lotr.client.gui.LOTRMapLabels",
        // Reika's mods
        "net.minecraft.client.audio.SoundCategory",
        "Reika.RotaryCraft.TileEntities.Processing.TileEntityFuelConverter$Conversions",
        "Reika.DragonAPI.ModInteract.Bees.BeeAlleleRegistry$Fertility",
        "Reika.DragonAPI.ModInteract.Bees.BeeAlleleRegistry$Speeds",
        "Reika.DragonAPI.ModInteract.Bees.BeeAlleleRegistry$Flowering",
        "Reika.DragonAPI.ModInteract.Bees.BeeAlleleRegistry$Territory",
        "Reika.DragonAPI.ModInteract.Bees.BeeAlleleRegistry$Life",
        "Reika.DragonAPI.ModInteract.Bees.ButterflyAlleleRegistry$Fertility",
        "Reika.DragonAPI.ModInteract.Bees.ButterflyAlleleRegistry$Life", "Reika.DragonAPI.ModRegistry.ModCropList",
        // Et Futurum Requiem
        "net.minecraft.world.WorldSettings$GameType",
        "ganymedes01.etfuturum.tileentities.TileEntityBanner$EnumBannerPattern",
        // EnderIO Addons
        "crazypants.enderio.ModObject",
        //
    };

    public static final Set<String> EXTENSIBLE_ENUMS = new HashSet<>(Arrays.asList(DEFAULT_EXTENSIBLE_ENUMS));

    /** Set during RFB construction if FalseTweaks is present, so STB texture mixins auto-disable (#256). */
    public static volatile boolean FALSETWEAKS_DETECTED = false;

    public static class ConfigObject {

        public String[] extensibleEnums;
    }

    private static volatile boolean isLoaded = false;

    public static synchronized void load() {
        if (isLoaded) {
            return;
        }
        final long startNanos = StartupProfiler.now();

        final Path gamePath = RetroFuturaBootstrap.API.gameDirectory();
        if (gamePath == null) {
            isLoaded = true;
            return;
        }
        final Path earlyConfigPath = gamePath.resolve("config")
            .resolve("lwjgl3ify-early.json");
        final Gson gson = new GsonBuilder().disableJdkUnsafe()
            .setPrettyPrinting()
            .create();
        ConfigObject cfg = new ConfigObject();
        boolean existed = false;
        String existingContents = null;
        if (Files.exists(earlyConfigPath)) {
            existed = true;
            try {
                existingContents = new String(
                    Files.readAllBytes(earlyConfigPath),
                    StandardCharsets.UTF_8);
                ConfigObject parsedConfig = gson.fromJson(existingContents, ConfigObject.class);
                if (Objects.nonNull(parsedConfig)) {
                    cfg = parsedConfig;
                }
            } catch (IOException | JsonParseException e) {
                System.err.println("[lwjgl3ify] Warning: Failed to read " + earlyConfigPath + ", using defaults: " + e.getMessage());
                cfg = new ConfigObject();
                existingContents = null;
            }
        }

        if (cfg.extensibleEnums != null) {
            for (String enumName : cfg.extensibleEnums) {
                if (enumName != null) {
                    final String trimmed = enumName.trim();
                    if (!trimmed.isEmpty()) {
                        EXTENSIBLE_ENUMS.add(trimmed);
                    }
                }
            }
        }
        cfg.extensibleEnums = EXTENSIBLE_ENUMS.toArray(new String[0]);

        // Avoid rewriting the config file and atomic rename on every boot when nothing changed
        final String serialized = gson.toJson(cfg);
        if (!existed || existingContents == null || !existingContents.equals(serialized)) {
            saveAtomic(earlyConfigPath, serialized);
        }
        isLoaded = true;
        StartupProfiler.record("EarlyConfig.load", startNanos);
    }

    private static void saveAtomic(Path earlyConfigPath, String jsonCfg) {
        final Path tmpPath = earlyConfigPath.resolveSibling(earlyConfigPath.getFileName().toString() + ".tmp");
        try {
            Files.createDirectories(earlyConfigPath.getParent());
            Files.write(tmpPath, jsonCfg.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmpPath, earlyConfigPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tmpPath, earlyConfigPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[lwjgl3ify] Warning: Failed to save " + earlyConfigPath + ": " + e.getMessage());
            try {
                Files.deleteIfExists(tmpPath);
            } catch (IOException ignored) {}
        }
    }
}
