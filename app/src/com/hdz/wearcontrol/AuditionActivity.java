package com.hdz.wearcontrol;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/** A document result can arrive while this activity is still hidden behind the picker. */
abstract class AuditionActivity extends Activity {
    private static final String PENDING_DOCUMENT = "wearears.pendingAuditionDocument";
    private final int documentRequest;
    private Uri selectedDocument;

    AuditionActivity(int documentRequest) {
        this.documentRequest = documentRequest;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String saved = state == null ? null : state.getString(PENDING_DOCUMENT);
        if (saved != null) selectedDocument = Uri.parse(saved);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (selectedDocument != null) state.putString(PENDING_DOCUMENT, selectedDocument.toString());
    }

    @Override protected final void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != documentRequest) return;
        Uri selected = result == RESULT_OK && data != null ? data.getData() : null;
        selectedDocument = selected != null && "content".equals(selected.getScheme()) ? selected : null;
    }

    @Override protected final void onPostResume() {
        super.onPostResume();
        Uri selected = selectedDocument;
        selectedDocument = null;
        if (selected != null && !isFinishing()) playDocument(selected);
    }

    abstract void playDocument(Uri document);
}
