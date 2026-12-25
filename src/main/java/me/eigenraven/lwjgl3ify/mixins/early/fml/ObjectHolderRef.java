package me.eigenraven.lwjgl3ify.mixins.early.fml;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import net.minecraft.init.Blocks;
import net.minecraft.util.RegistryNamespaced;

import org.apache.logging.log4j.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import com.google.common.base.Throwables;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.registry.GameData;
import me.eigenraven.lwjgl3ify.UnsafeHacks;

@Mixin(targets = { "cpw.mods.fml.common.registry.ObjectHolderRef" }, remap = false)
public class ObjectHolderRef {

    @Shadow(remap = false)
    private Field field;

    @Shadow(remap = false)
    private String injectedObject;

    @Shadow(remap = false)
    private boolean isBlock;

    @Shadow(remap = false)
    private boolean isItem;

    /**
     * @author eigenraven
     * @reason Simple helper function
     */
    @Overwrite(remap = false)
    public static void makeWritable(Field f) {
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
    @Overwrite(remap = false)
    public void apply() {
        if (field == null) {
            return;
        }
        Object thing;
        RegistryNamespaced registry;
        if (isBlock) {
            registry = GameData.getBlockRegistry();
            thing = registry != null ? registry.getObject(injectedObject) : null;
            if (thing == Blocks.air) {
                thing = null;
            }
        } else if (isItem) {
            registry = GameData.getItemRegistry();
            thing = registry != null ? registry.getObject(injectedObject) : null;
        } else {
            thing = null;
        }

        if (thing == null) {
            if (FMLLog.getLogger()
                .isEnabled(Level.DEBUG)) {
                FMLLog.getLogger()
                    .log(
                        Level.DEBUG,
                        "Unable to lookup {} for {}. This means the object wasn't registered. It's likely just mod options.",
                        injectedObject,
                        field);
            }
            return;
        }
        try {
            if (Modifier.isFinal(field.getModifiers()) && UnsafeHacks.isUnsafeAvailable()) {
                UnsafeHacks.setField(field, null, thing);
                if (FMLLog.getLogger()
                    .isEnabled(Level.TRACE)) {
                    FMLLog.finer("Set final field " + field.toString() + " to " + thing);
                }
            } else {
                field.set(null, thing);
                if (FMLLog.getLogger()
                    .isEnabled(Level.TRACE)) {
                    FMLLog.finer("Set field " + field.toString() + " to " + thing);
                }
            }
        } catch (Throwable e) {
            try {
                UnsafeHacks.setField(field, null, thing);
                if (FMLLog.getLogger()
                    .isEnabled(Level.TRACE)) {
                    FMLLog.finer("Set final field " + field.toString() + " to " + thing);
                }
            } catch (Throwable fallbackError) {
                FMLLog.log(
                    Level.WARN,
                    e,
                    "Unable to set %s with value %s (%s)",
                    this.field,
                    thing,
                    this.injectedObject);
            }
        }
    }
}
