package com.hdz.wearcontrol;

/** Native Q30/Q35 factory presets. Gains are in tenths of a decibel, in wire band order. */
final class SoundcoreEqualizer {
    private SoundcoreEqualizer() { }
    static final SoundPreset[] PRESETS = {
        new SoundPreset(0, "声阔标志音效", "Soundcore Signature"),
        new SoundPreset(1, "原声", "Acoustic"),
        new SoundPreset(2, "低音增强", "Bass Booster"),
        new SoundPreset(3, "低音减弱", "Bass Reducer"),
        new SoundPreset(4, "古典", "Classical"),
        new SoundPreset(5, "播客", "Podcast"),
        new SoundPreset(6, "舞曲", "Dance"),
        new SoundPreset(7, "深沉", "Deep"),
        new SoundPreset(8, "电子", "Electronic"),
        new SoundPreset(9, "平坦", "Flat"),
        new SoundPreset(10, "嘻哈", "Hip-Hop"),
        new SoundPreset(11, "爵士", "Jazz"),
        new SoundPreset(12, "拉丁", "Latin"),
        new SoundPreset(13, "沙发音乐", "Lounge"),
        new SoundPreset(14, "钢琴", "Piano"),
        new SoundPreset(15, "流行", "Pop"),
        new SoundPreset(16, "节奏布鲁斯", "R&B"),
        new SoundPreset(17, "摇滚", "Rock"),
        new SoundPreset(18, "小音箱", "Small Speakers"),
        new SoundPreset(19, "朗读", "Spoken Word"),
        new SoundPreset(20, "高音增强", "Treble Booster"),
        new SoundPreset(21, "高音减弱", "Treble Reducer")
    };
    private static final int[][] GAINS = {
        {0, 0, 0, 0, 0, 0, 0, 0},
        {40, 10, 20, 20, 40, 40, 40, 20},
        {40, 30, 10, 0, 0, 0, 0, 0},
        {-40, -30, -10, 0, 0, 0, 0, 0},
        {30, 30, -20, -20, 0, 20, 30, 40},
        {-30, 20, 40, 40, 30, 20, 0, -20},
        {20, -30, -10, 10, 20, 20, 10, -30},
        {20, 10, 30, 30, 20, -20, -40, -50},
        {30, 20, -20, 20, 10, 20, 30, 30},
        {-20, -20, -10, 0, 0, 0, -20, -20},
        {20, 30, -10, -10, 20, -10, 20, 30},
        {20, 20, -20, -20, 0, 20, 30, 40},
        {0, 0, -20, -20, -20, 0, 30, 50},
        {-10, 20, 40, 30, 0, -20, 20, 10},
        {0, 30, 30, 20, 40, 50, 30, 40},
        {-10, 10, 30, 30, 10, -10, -20, -30},
        {60, 20, -20, -20, 20, 30, 30, 40},
        {30, 20, -10, -10, 10, 30, 30, 30},
        {40, 30, 10, 0, -20, -30, -40, -40},
        {-30, -20, 10, 20, 20, 10, 0, -30},
        {-20, -20, -20, -10, 10, 20, 20, 40},
        {0, 0, 0, -20, -30, -40, -40, -60}
    };
    static byte[] payload(int preset) {
        if (preset < 0 || preset >= GAINS.length) return null;
        byte[] data = new byte[10];
        data[0] = (byte) preset;
        for (int i = 0; i < 8; i++) data[i + 2] = (byte) (120 + GAINS[preset][i]);
        return data;
    }
}
