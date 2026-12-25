package me.eigenraven.lwjgl3ify.mixins.early.fml;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import net.minecraft.item.ItemStack;

import org.apache.logging.log4j.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import com.google.common.base.Throwables;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.registry.GameRegistry;
import me.eigenraven.lwjgl3ify.UnsafeHacks;

@Mixin(targets = { "cpw.mods.fml.common.registry.ItemStackHolderRef" }, remap = false)
public class ItemStackHolderRef {

    @Shadow(remap = false)
    private Field field;

    @Shadow(remap = false)
    private String itemName;

    @Shadow(remap = false)
    private int meta;

    @Shadow(remap = false)
    private String serializednbt;

    /**
     * @author eigenraven
     * @reason Simple helper function
     */
    @Overwrite(remap = false)
    private static void makeWritable(Field f) {
        try {
            f.setAccessible(true);
        } catch (Throwable e) {
            if (!UnsafeHacks.isUnsafeAvailable()) {
                throw Throwables.propagate(e);
            }
        }
    }

    /**
     * @author eigenraven
     * @reason Logic has to be significantly altered
     */
    @Overwrite
    public void apply() {
        if (field == null) {
            return;
        }
        ItemStack is;
        try {
            is = GameRegistry.makeItemStack(itemName, meta, 1, serializednbt);
        } catch (RuntimeException e) {
            FMLLog.getLogger()
                .log(
                    Level.ERROR,
                    "Caught exception processing itemstack {},{},{} in annotation at {}.{}",
                    itemName,
                    meta,
                    serializednbt,
                    field.getDeclaringClass()
                        .getName(),
                    field.getName());
            throw e;
        }
        try {
            if (Modifier.isFinal(field.getModifiers()) && UnsafeHacks.isUnsafeAvailable()) {
                UnsafeHacks.setField(field, null, is);
            } else {
                field.set(null, is);
            }
        } catch (Throwable e) {
            try {
                UnsafeHacks.setField(field, null, is);
            } catch (Throwable fallbackError) {
                FMLLog.getLogger()
                    .log(
                        Level.WARN,
                        "Unable to set {} with value {},{},{}",
                        this.field,
                        this.itemName,
                        this.meta,
                        this.serializednbt);
            }
        }
    }
}
