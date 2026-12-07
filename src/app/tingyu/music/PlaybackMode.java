package app.tingyu.music;

import java.util.Random;

/** Playback-mode transitions are shared by automatic completion and manual track controls. */
enum PlaybackMode {
    ALL("all"), ONE("one"), SHUFFLE("shuffle"), ORDER("order");

    final String key;
    PlaybackMode(String key) { this.key = key; }

    static PlaybackMode fromKey(String key) {
        for (PlaybackMode mode : values()) if (mode.key.equals(key)) return mode;
        return ALL;
    }
    PlaybackMode next() {
        PlaybackMode[] modes = values();
        return modes[(ordinal() + 1) % modes.length];
    }
    int trackIndex(int current, int count, int delta, boolean completed, Random random) {
        if (count <= 0 || (completed && this == ORDER && current == count - 1)) return -1;
        if (completed && this == ONE) return current;
        if (this == SHUFFLE && delta > 0 && count > 1) return (current + 1 + random.nextInt(count - 1)) % count;
        return Math.floorMod(current + delta, count);
    }
}
