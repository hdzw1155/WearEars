package android.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

public class Activity extends Context {
    public static final int RESULT_OK = -1, RESULT_CANCELED = 0;
    private boolean finishing;
    public void finish() { finishing = true; }
    public boolean isFinishing() { return finishing; }
    protected void onCreate(Bundle state) {}
    protected void onSaveInstanceState(Bundle state) {}
    protected void onActivityResult(int request, int result, Intent data) {}
    protected void onPostResume() {}
}
