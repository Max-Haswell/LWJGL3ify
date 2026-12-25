/*
 * Minecraft Forge Copyright (c) 2016-2019. This library is free software; you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the Free Software Foundation version 2.1 of
 * the License. This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even
 * the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public
 * License for more details. You should have received a copy of the GNU Lesser General Public License along with this
 * library; if not, write to the Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301
 * USA
 */
package me.eigenraven.lwjgl3ify;

import java.lang.reflect.Field;
import java.util.Optional;

@SuppressWarnings({ "restriction", "sunapi" })
public class UnsafeHacks {

    private static final sun.misc.Unsafe UNSAFE;

    static {
        sun.misc.Unsafe found = null;
        try {
            final Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            found = (sun.misc.Unsafe) theUnsafe.get(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            System.err.println(
                "[lwjgl3ify] Failed to obtain sun.misc.Unsafe. Ensure --sun-misc-unsafe-memory-access=allow is passed on Java 23+ (including Java 27). Cause: "
                    + e);
        }
        UNSAFE = found;
    }

    public static boolean isUnsafeAvailable() {
        return UNSAFE != null;
    }

    private static sun.misc.Unsafe requireUnsafe() {
        if (UNSAFE == null) {
            throw new IllegalStateException(
                "sun.misc.Unsafe is unavailable. On Java 23+ (including Java 27), pass --sun-misc-unsafe-memory-access=allow.");
        }
        return UNSAFE;
    }

    @SuppressWarnings("unchecked")
    public static <T> T newInstance(Class<T> clazz) {
        try {
            return (T) requireUnsafe().allocateInstance(clazz);
        } catch (InstantiationException e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    public static <T> T getField(Field field, Object object) {
        final sun.misc.Unsafe unsafe = requireUnsafe();
        if (object == null) {
            long offset = unsafe.staticFieldOffset(field);
            Object base = unsafe.staticFieldBase(field);
            return (T) unsafe.getObjectVolatile(base, offset);
        } else {
            long offset = unsafe.objectFieldOffset(field);
            return (T) unsafe.getObjectVolatile(object, offset);
        }
    }

    public static void setField(Field data, Object object, Object value) {
        final sun.misc.Unsafe unsafe = requireUnsafe();
        if (object == null) {
            long offset = unsafe.staticFieldOffset(data);
            Object base = unsafe.staticFieldBase(data);
            unsafe.putObjectVolatile(base, offset, value);
        } else {
            long offset = unsafe.objectFieldOffset(data);
            unsafe.putObjectVolatile(object, offset, value);
        }
    }

    public static int getIntField(Field field, Object object) {
        final sun.misc.Unsafe unsafe = requireUnsafe();
        if (object == null) {
            long offset = unsafe.staticFieldOffset(field);
            Object base = unsafe.staticFieldBase(field);
            return unsafe.getIntVolatile(base, offset);
        } else {
            long offset = unsafe.objectFieldOffset(field);
            return unsafe.getIntVolatile(object, offset);
        }
    }

    public static void setIntField(Field data, Object object, int value) {
        final sun.misc.Unsafe unsafe = requireUnsafe();
        if (object == null) {
            long offset = unsafe.staticFieldOffset(data);
            Object base = unsafe.staticFieldBase(data);
            unsafe.putIntVolatile(base, offset, value);
        } else {
            long offset = unsafe.objectFieldOffset(data);
            unsafe.putIntVolatile(object, offset, value);
        }
    }

    // Make sure we don't crash if any future versions change field names
    private static Optional<Field> findField(Class<?> clazz, String name) {
        for (Field f : clazz.getDeclaredFields()) {
            if (f.getName()
                .equals(name)) {
                return Optional.of(f);
            }
        }
        return Optional.empty();
    }

    public static void cleanEnumCache(Class<? extends Enum<?>> enumClass) throws Exception {
        findField(Class.class, "enumConstantDirectory").ifPresent(f -> setField(f, enumClass, null));
        findField(Class.class, "enumConstants").ifPresent(f -> setField(f, enumClass, null));
        findField(Class.class, "enumVars").ifPresent(f -> setField(f, enumClass, null));
    }
}
