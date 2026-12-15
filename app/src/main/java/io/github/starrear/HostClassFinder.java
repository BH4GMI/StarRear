package io.github.starrear;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Best-effort, reflection-only discovery of classes shipped in the host APK.
 * Used so hooks do not depend solely on obfuscated class names that change
 * between HyperOS / subscreencenter releases.
 */
final class HostClassFinder {
    private static final Map<ClassLoader, List<String>> CACHE =
            Collections.synchronizedMap(new WeakHashMap<ClassLoader, List<String>>());

    private HostClassFinder() {}

    static List<String> classNames(ClassLoader loader) {
        if (loader == null) return Collections.emptyList();
        List<String> cached = CACHE.get(loader);
        if (cached != null) return cached;
        List<String> names = new ArrayList<>();
        try {
            Object pathList = getFieldValue(loader, "pathList");
            Object elements = pathList != null ? getFieldValue(pathList, "dexElements") : null;
            if (elements != null && elements.getClass().isArray()) {
                int len = java.lang.reflect.Array.getLength(elements);
                for (int i = 0; i < len; i++) {
                    Object element = java.lang.reflect.Array.get(elements, i);
                    Object dexFile = element != null ? getFieldValue(element, "dexFile") : null;
                    if (dexFile == null) continue;
                    collectDexEntries(dexFile, names);
                }
            }
        } catch (Throwable ignored) {
        }
        if (names.isEmpty()) {
            names = Collections.emptyList();
        } else {
            names = Collections.unmodifiableList(names);
        }
        CACHE.put(loader, names);
        return names;
    }

    private static void collectDexEntries(Object dexFile, List<String> out) {
        try {
            Method m = dexFile.getClass().getMethod("entries");
            Object res = m.invoke(dexFile);
            if (res instanceof Enumeration) {
                Enumeration<?> e = (Enumeration<?>) res;
                while (e.hasMoreElements()) {
                    Object v = e.nextElement();
                    if (v instanceof String) out.add((String) v);
                }
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Method m = dexFile.getClass().getMethod("getClassNameList");
            Object res = m.invoke(dexFile);
            if (res instanceof String[]) {
                Collections.addAll(out, (String[]) res);
            }
        } catch (Throwable ignored) {
        }
    }

    static List<Class<?>> loadMatching(ClassLoader loader, String simpleNameSuffix) {
        List<Class<?>> result = new ArrayList<>();
        if (loader == null || simpleNameSuffix == null) return result;
        for (String name : classNames(loader)) {
            int dot = name.lastIndexOf('.');
            String simple = dot >= 0 ? name.substring(dot + 1) : name;
            if (!simple.endsWith(simpleNameSuffix)) continue;
            try {
                result.add(Class.forName(name, false, loader));
            } catch (Throwable ignored) {
            }
        }
        return result;
    }

    static Class<?> findFirst(ClassLoader loader, String simpleNameSuffix) {
        List<Class<?>> list = loadMatching(loader, simpleNameSuffix);
        return list.isEmpty() ? null : list.get(0);
    }

    static Object getFieldValue(Object target, String name) {
        if (target == null || name == null) return null;
        for (Class<?> c = target.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
