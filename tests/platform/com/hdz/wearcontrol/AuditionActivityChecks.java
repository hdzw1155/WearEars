package com.hdz.wearcontrol;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

public final class AuditionActivityChecks {
    private static final int REQUEST = 41;
    private static final String SONG = "content://documents/music/42";

    private static final class Screen extends AuditionActivity {
        final List<String> played = new ArrayList<>();
        Screen() { super(REQUEST); }
        @Override void playDocument(Uri document) { played.add(document.toString()); }
    }

    public static void main(String[] args) {
        Intent song = new Intent().setData(Uri.parse(SONG));
        Screen old = new Screen();
        old.onCreate(null);
        old.onActivityResult(REQUEST, Screen.RESULT_OK, song);
        old.onActivityResult(9, Screen.RESULT_CANCELED, null);
        assert old.played.isEmpty() : "Picker returned while the audition is hidden";

        Bundle saved = new Bundle();
        old.onSaveInstanceState(saved);
        Screen current = new Screen();
        current.onCreate(saved);
        current.onPostResume();
        current.onPostResume();
        assert current.played.equals(List.of(SONG)) : "A restored selection should play exactly once";

        current.onActivityResult(REQUEST, Screen.RESULT_OK, song);
        current.onActivityResult(REQUEST, Screen.RESULT_CANCELED, null);
        current.onPostResume();
        current.onActivityResult(REQUEST, Screen.RESULT_OK, new Intent().setData(Uri.parse("file:///tmp/a")));
        current.onPostResume();
        assert current.played.size() == 1 : "Ignore cancelled selections and non-document URIs";

        current.onActivityResult(REQUEST, Screen.RESULT_OK, song);
        current.finish();
        current.onPostResume();
        assert current.played.size() == 1 : "A finishing screen cannot start a preview";
        System.out.println("PASS audition picker lifecycle checks");
    }
}
