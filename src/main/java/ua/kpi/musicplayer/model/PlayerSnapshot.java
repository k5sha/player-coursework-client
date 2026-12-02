package ua.kpi.musicplayer.model;

import ua.kpi.musicplayer.audio.equalizer.Equalizer;
import ua.kpi.musicplayer.audio.queue.PlaybackQueue;

public final class PlayerSnapshot {

    private final long activePlaylistId;
    private final int currentIndex;
    private final PlaybackQueue.RepeatMode repeatMode;
    private final boolean shuffle;
    private final float volume;
    private final float[] equalizerBands;
    private final double positionSeconds;

    public PlayerSnapshot(int currentIndex,
                          PlaybackQueue.RepeatMode repeatMode,
                          boolean shuffle,
                          float volume,
                          float[] equalizerBands,
                          double positionSeconds) {
        this(-1, currentIndex, repeatMode, shuffle, volume, equalizerBands, positionSeconds);
    }

    public PlayerSnapshot(long activePlaylistId,
                          int currentIndex,
                          PlaybackQueue.RepeatMode repeatMode,
                          boolean shuffle,
                          float volume,
                          float[] equalizerBands,
                          double positionSeconds) {
        this.activePlaylistId = activePlaylistId;
        this.currentIndex = currentIndex;
        this.repeatMode = repeatMode == null ? PlaybackQueue.RepeatMode.OFF : repeatMode;
        this.shuffle = shuffle;
        this.volume = volume;
        this.equalizerBands = equalizerBands == null
                ? new float[Equalizer.BAND_COUNT]
                : equalizerBands.clone();
        this.positionSeconds = Math.max(0.0, positionSeconds);
    }

    public long getActivePlaylistId() {
        return activePlaylistId;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public PlaybackQueue.RepeatMode getRepeatMode() {
        return repeatMode;
    }

    public boolean isShuffle() {
        return shuffle;
    }

    public float getVolume() {
        return volume;
    }

    public float[] getEqualizerBands() {
        return equalizerBands.clone();
    }

    public double getPositionSeconds() {
        return positionSeconds;
    }
}
