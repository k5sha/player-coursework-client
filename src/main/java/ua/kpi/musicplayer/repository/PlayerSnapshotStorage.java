package ua.kpi.musicplayer.repository;

import ua.kpi.musicplayer.audio.equalizer.Equalizer;
import ua.kpi.musicplayer.audio.queue.PlaybackQueue;
import ua.kpi.musicplayer.model.PlayerSnapshot;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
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
        properties.setProperty("activePlaylistId", String.valueOf(snapshot.getActivePlaylistId()));
        properties.setProperty("currentIndex", String.valueOf(snapshot.getCurrentIndex()));
        properties.setProperty("repeatMode", snapshot.getRepeatMode().name());
        properties.setProperty("shuffle", String.valueOf(snapshot.isShuffle()));
        properties.setProperty("volume", String.valueOf(snapshot.getVolume()));
        properties.setProperty("positionSeconds", String.valueOf(snapshot.getPositionSeconds()));

        float[] bands = snapshot.getEqualizerBands();
        for (int band = 0; band < bands.length; band++) {
            properties.setProperty("equalizer." + band, String.valueOf(bands[band]));
        }

        Path target = stateFile.toAbsolutePath().normalize();
        Path directory = target.getParent() == null ? Path.of(".") : target.getParent();
        Path temp = null;
        try {
            Files.createDirectories(directory);
            temp = Files.createTempFile(directory, target.getFileName().toString(), ".tmp");
            try (OutputStream output = Files.newOutputStream(temp,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                properties.store(output, "Music player state");
            }

            if (Files.isRegularFile(target)) {
                Path backup = backupFile(target);
                try {
                    Files.copy(target, backup,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.COPY_ATTRIBUTES);
                } catch (IOException e) {
                    System.err.println("[STATE] Не вдалося створити резервну копію: " + e.getMessage());
                }
            }

            try {
                Files.move(temp, target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            System.err.println("[STATE] Не вдалося зберегти стан: " + e.getMessage());
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // тимчасовий файл залишиться для діагностики
                }
            }
        }
    }

    public Optional<PlayerSnapshot> load() {
        Optional<PlayerSnapshot> primary = load(stateFile);
        return primary.isPresent() ? primary : load(backupFile(stateFile));
    }

    private Optional<PlayerSnapshot> load(Path file) {
        if (!Files.exists(file)) {
            return Optional.empty();
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
            if (!properties.containsKey("currentIndex")) {
                return Optional.empty();
            }

            float[] bands = new float[Equalizer.BAND_COUNT];
            for (int band = 0; band < bands.length; band++) {
                bands[band] = Float.parseFloat(properties.getProperty("equalizer." + band, "0"));
            }

            return Optional.of(new PlayerSnapshot(
                    Long.parseLong(properties.getProperty("activePlaylistId", "-1")),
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

    private static Path backupFile(Path stateFile) {
        return stateFile.resolveSibling(stateFile.getFileName().toString() + ".bak");
    }
}
