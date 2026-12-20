package android.os;

import java.util.HashMap;

public class Bundle {
    private final HashMap<String, String> strings = new HashMap<>();
    public String getString(String key) { return strings.get(key); }
    public void putString(String key, String value) { strings.put(key, value); }
}
