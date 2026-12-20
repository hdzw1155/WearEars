package android.media.audiofx;

public class AudioEffect {
    public interface OnControlStatusChangeListener {
        void onControlStatusChange(AudioEffect effect, boolean control);
    }
    public interface OnEnableStatusChangeListener {
        void onEnableStatusChange(AudioEffect effect, boolean enabled);
    }
    public OnControlStatusChangeListener controlListener;
    public boolean control = true, enabled, released;
    public void setControlStatusListener(OnControlStatusChangeListener listener) { controlListener = listener; }
    public void setEnableStatusListener(OnEnableStatusChangeListener listener) {}
    public boolean hasControl() { return control; }
    public boolean getEnabled() { return enabled; }
    public int setEnabled(boolean value) {
        if (!control) throw new AssertionError("Changed another owner's state");
        enabled = value;
        return 0;
    }
    public void release() { released = true; }
}
