package ua.kpi.musicplayer.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ua.kpi.musicplayer.audio.queue.PlaybackQueue;
import ua.kpi.musicplayer.model.PlayerSnapshot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerSnapshotStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void savesAndRestoresAllFieldsIncludingPlaylist() {
        Path state = tempDir.resolve("state.properties");
        PlayerSnapshotStorage storage = new PlayerSnapshotStorage(state);
        PlayerSnapshot snapshot = new PlayerSnapshot(
                42, 3, PlaybackQueue.RepeatMode.ALL, true, 0.7f,
                new float[]{1.0f, -2.0f, 3.0f}, 15.5);

        storage.save(snapshot);

        Optional<PlayerSnapshot> loaded = storage.load();
        assertTrue(loaded.isPresent());
        assertEquals(42, loaded.get().getActivePlaylistId());
        assertEquals(3, loaded.get().getCurrentIndex());
        assertEquals(PlaybackQueue.RepeatMode.ALL, loaded.get().getRepeatMode());
        assertTrue(loaded.get().isShuffle());
        assertEquals(0.7f, loaded.get().getVolume(), 0.001f);
        assertEquals(15.5, loaded.get().getPositionSeconds(), 0.001);
        assertEquals(3, loaded.get().getEqualizerBands().length);
    }

    @Test
    void corruptPrimaryFileFallsBackToBackup() {
        Path state = tempDir.resolve("state.properties");
        PlayerSnapshotStorage storage = new PlayerSnapshotStorage(state);

        storage.save(new PlayerSnapshot(
                7, 1, PlaybackQueue.RepeatMode.OFF, false, 1.0f,
                new float[]{0, 0, 0}, 1.0));
        storage.save(new PlayerSnapshot(
                8, 2, PlaybackQueue.RepeatMode.ONE, false, 0.5f,
                new float[]{0, 0, 0}, 2.0));

        try {
            Files.writeString(state, "not-a-valid-state");
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        Optional<PlayerSnapshot> loaded = storage.load();
        assertTrue(loaded.isPresent());
        assertEquals(7, loaded.get().getActivePlaylistId());
        assertEquals(1, loaded.get().getCurrentIndex());
    }
}
