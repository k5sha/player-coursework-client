package ua.kpi.musicplayer.repository;

import ua.kpi.musicplayer.audio.equalizer.Equalizer;
import ua.kpi.musicplayer.audio.queue.PlaybackQueue;
import ua.kpi.musicplayer.model.PlayerSnapshot;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;

public class PlayerSnapshotStorage {

    private final Path stateFile;

    public PlayerSnapshotStorage() {
        this(Path.of(System.getProperty("user.home"), "musicplayer-state.properties"));
    }

    public PlayerSnapshotStorage(Path stateFile) {
        this.stateFile = stateFile;
    }

    public void save(PlayerSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }

        Properties properties = new Properties();
        properties.setProperty("currentIndex", String.valueOf(snapshot.getCurrentIndex()));
        properties.setProperty("repeatMode", snapshot.getRepeatMode().name());
        properties.setProperty("shuffle", String.valueOf(snapshot.isShuffle()));
        properties.setProperty("volume", String.valueOf(snapshot.getVolume()));
        properties.setProperty("positionSeconds", String.valueOf(snapshot.getPositionSeconds()));

        float[] bands = snapshot.getEqualizerBands();
        for (int band = 0; band < bands.length; band++) {
            properties.setProperty("equalizer." + band, String.valueOf(bands[band]));
        }

        try (OutputStream output = Files.newOutputStream(stateFile)) {
            properties.store(output, "Music player state");
        } catch (IOException ignored) {
            // Немає доступу до файлу стану — зберігаємо без нього
        }
    }

    public Optional<PlayerSnapshot> load() {
        if (!Files.exists(stateFile)) {
            return Optional.empty();
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(stateFile)) {
            properties.load(input);

            float[] bands = new float[Equalizer.BAND_COUNT];
            for (int band = 0; band < bands.length; band++) {
                bands[band] = Float.parseFloat(properties.getProperty("equalizer." + band, "0"));
            }

            return Optional.of(new PlayerSnapshot(
                    Integer.parseInt(properties.getProperty("currentIndex", "-1")),
                    PlaybackQueue.RepeatMode.valueOf(properties.getProperty("repeatMode", "OFF")),
                    Boolean.parseBoolean(properties.getProperty("shuffle", "false")),
                    Float.parseFloat(properties.getProperty("volume", "1")),
                    bands,
                    Double.parseDouble(properties.getProperty("positionSeconds", "0"))));
        } catch (IOException | RuntimeException ignored) {
            return Optional.empty();
        }
    }
}
