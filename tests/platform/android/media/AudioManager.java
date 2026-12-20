package android.media;

import java.util.ArrayList;
import java.util.List;

public class AudioManager {
    public final List<AudioDeviceInfo> outputs = new ArrayList<>();
    public List<AudioDeviceInfo> getAudioDevicesForAttributes(AudioAttributes attributes) { return outputs; }
}
