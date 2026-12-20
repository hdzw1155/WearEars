package android.net;

import java.net.URI;

public class Uri {
    private final URI value;
    private Uri(String text) { value = URI.create(text); }
    public static Uri parse(String text) { return new Uri(text); }
    public String getScheme() { return value.getScheme(); }
    @Override public String toString() { return value.toString(); }
}
