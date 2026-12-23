package dev.kxki.keyapp;

import android.content.SharedPreferences;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Preferences kept in memory. */
public final class FakePreferences {
    private final Map<String, Object> values = new HashMap<>();
    private final SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[] {SharedPreferences.Editor.class},
            (proxy, method, arguments) -> {
                switch (method.getName()) {
                    case "apply": return null;
                    case "commit": return true;
                    case "clear": values.clear(); return proxy;
                    case "remove": values.remove(arguments[0]); return proxy;
                    default: values.put((String) arguments[0], arguments[1]); return proxy;
                }
            });
    public final SharedPreferences proxy = (SharedPreferences) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[] {SharedPreferences.class},
            (proxy, method, arguments) -> {
                switch (method.getName()) {
                    case "edit": return editor;
                    case "getAll": return values;
                    case "contains": return values.containsKey(arguments[0]);
                    default: return values.getOrDefault(arguments[0], arguments[1]);
                }
            });
}
