package mod.azure.ovomorphosis.compat.gun;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

final class Reflection {

    private Reflection() {}

    static Class<?> find(String... names) {
        for (String name : names) {
            try {
                return Class.forName(name, false, Reflection.class.getClassLoader());
            } catch (ClassNotFoundException ignored) {
                continue;
            }
        }
        throw new IllegalStateException("Missing class " + String.join(" or ", names));
    }

    static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Missing field " + owner.getName() + "." + name, e);
        }
    }

    static Method method(Class<?> owner, String name, Class<?>... parameters) {
        try {
            Method method = owner.getMethod(name, parameters);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Missing method " + owner.getName() + "." + name, e);
        }
    }

    static Object get(Field field, Object target) {
        try {
            return field.get(target);
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    static Object call(Method method, Object target, Object... arguments) {
        try {
            return method.invoke(target, arguments);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
