package ua.kpi.musicplayer.repository;

import ua.kpi.musicplayer.model.Playlist;
import ua.kpi.musicplayer.model.Track;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TrackStorage {

    public static final String DEFAULT_PLAYLIST_NAME = "Базовий плейлист";

    private static final String DEFAULT_FILE_NAME = "musicplayer.db";

    private final Path databasePath;

    public TrackStorage() {
        this(Path.of(System.getProperty("user.home"), DEFAULT_FILE_NAME));
    }

    public TrackStorage(Path databasePath) {
        this.databasePath = databasePath;
        Path parent = databasePath.toAbsolutePath().getParent();
        if (parent != null) {
            try {
                Files.createDirectories(parent);
            } catch (IOException e) {
                throw new IllegalStateException(
                        "Не вдалося створити каталог для бази даних: " + parent, e);
            }
        }
    }

    public List<Playlist> loadPlaylists() {
        List<Playlist> playlists = new ArrayList<>();
        String sql = "SELECT id, name FROM playlists ORDER BY position, id";

        try (Connection connection = connect();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                playlists.add(new Playlist(resultSet.getLong("id"), resultSet.getString("name")));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося завантажити плейлисти з бази даних", e);
        }

        return playlists;
    }

    public long getDefaultPlaylistId() {
        try (Connection connection = connect()) {
            return findDefaultPlaylistId(connection);
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося визначити базовий плейлист", e);
        }
    }

    public Playlist createPlaylist(String name) {
        String playlistName = name == null ? "" : name.trim();
        if (playlistName.isEmpty()) {
            throw new IllegalArgumentException("Назва плейлиста не може бути порожньою");
        }

        try (Connection connection = connect()) {
            if (playlistExists(connection, playlistName)) {
                throw new IllegalStateException("Плейлист з такою назвою вже існує");
            }

            int position = nextPlaylistPosition(connection);
            String sql = "INSERT INTO playlists (name, position) VALUES (?, ?)";
            try (PreparedStatement insert = connection.prepareStatement(
                    sql, Statement.RETURN_GENERATED_KEYS)) {
                insert.setString(1, playlistName);
                insert.setInt(2, position);
                insert.executeUpdate();

                try (ResultSet keys = insert.getGeneratedKeys()) {
                    keys.next();
                    long playlistId = keys.getLong(1);
                    unmarkPlaylistDeleted(connection, playlistName);
                    return new Playlist(playlistId, playlistName);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося створити плейлист", e);
        }
    }

    public void markPlaylistDeleted(String name) {
        String playlistName = name == null ? "" : name.trim();
        if (playlistName.isEmpty()) {
            return;
        }

        String sql = "INSERT OR IGNORE INTO deleted_playlists (name) VALUES (?)";
        try (Connection connection = connect();
             PreparedStatement insert = connection.prepareStatement(sql)) {
            insert.setString(1, playlistName);
            insert.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося зберегти позначку видаленого плейлиста", e);
        }
    }

    public void unmarkPlaylistDeleted(String name) {
        String playlistName = name == null ? "" : name.trim();
        if (playlistName.isEmpty()) {
            return;
        }

        try (Connection connection = connect()) {
            unmarkPlaylistDeleted(connection, playlistName);
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося прибрати позначку видаленого плейлиста", e);
        }
    }

    public Set<String> getDeletedPlaylistNames() {
        Set<String> names = new HashSet<>();
        String sql = "SELECT name FROM deleted_playlists";

        try (Connection connection = connect();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(sql)) {
            while (resultSet.next()) {
                names.add(resultSet.getString("name"));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося завантажити позначки видалених плейлистів", e);
        }

        return names;
    }

    private void unmarkPlaylistDeleted(Connection connection, String name) throws SQLException {
        try (PreparedStatement delete = connection.prepareStatement(
                "DELETE FROM deleted_playlists WHERE name = ?")) {
            delete.setString(1, name);
            delete.executeUpdate();
        }
    }

    public void deletePlaylist(long playlistId) {
        try (Connection connection = connect()) {
            if (playlistId == findDefaultPlaylistId(connection)) {
                throw new IllegalStateException("Базовий плейлист не можна видалити");
            }

            connection.setAutoCommit(false);

            try {
                try (PreparedStatement deleteLinks = connection.prepareStatement(
                        "DELETE FROM playlist_tracks WHERE playlist_id = ?")) {
                    deleteLinks.setLong(1, playlistId);
                    deleteLinks.executeUpdate();
                }

                try (PreparedStatement deletePlaylist = connection.prepareStatement(
                        "DELETE FROM playlists WHERE id = ?")) {
                    deletePlaylist.setLong(1, playlistId);
                    deletePlaylist.executeUpdate();
                }

                deleteUnusedTracks(connection);
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося видалити плейлист", e);
        }
    }

    public List<Track> loadTracks(long playlistId) {
        List<Track> tracks = new ArrayList<>();
        String sql = "SELECT tracks.title, tracks.artist, tracks.album, tracks.duration_ms, "
                + "tracks.location, tracks.file_name, tracks.server_id, tracks.local_only FROM tracks "
                + "JOIN playlist_tracks ON playlist_tracks.track_id = tracks.id "
                + "WHERE playlist_tracks.playlist_id = ? ORDER BY playlist_tracks.position";

        try (Connection connection = connect();
             PreparedStatement select = connection.prepareStatement(sql)) {
            select.setLong(1, playlistId);
            try (ResultSet resultSet = select.executeQuery()) {
                while (resultSet.next()) {
                    Track track = new Track();
                    track.setTitle(resultSet.getString("title"));
                    track.setArtist(resultSet.getString("artist"));
                    track.setAlbum(resultSet.getString("album"));
                    track.setDurationMs(resultSet.getLong("duration_ms"));
                    track.setLocation(resultSet.getString("location"));
                    track.setFileName(resultSet.getString("file_name"));
                    track.setServerId(resultSet.getLong("server_id"));
                    track.setLocalOnly(resultSet.getInt("local_only") != 0);
                    tracks.add(track);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося завантажити треки з бази даних", e);
        }

        return tracks;
    }

    public void updateTrackLocation(String oldLocation, String newLocation) {
        if (oldLocation == null || newLocation == null || oldLocation.equals(newLocation)) {
            return;
        }

        String sql = "UPDATE tracks SET location = ? WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement update = connection.prepareStatement(sql)) {
            update.setString(1, newLocation);
            update.setString(2, oldLocation);
            update.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося оновити шлях треку", e);
        }
    }

    public void updateTrackServerId(String location, long serverId) {
        if (location == null || location.isBlank() || serverId <= 0) {
            return;
        }

        String sql = "UPDATE tracks SET server_id = ? WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement update = connection.prepareStatement(sql)) {
            update.setLong(1, serverId);
            update.setString(2, location);
            update.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося оновити id треку на сервері", e);
        }
    }

    public void updateTrackMetadata(Track track) {
        if (track == null || track.getLocation() == null || track.getLocation().isBlank()) {
            return;
        }

        String sql = "UPDATE tracks SET title = ?, artist = ?, album = ?, duration_ms = ?, "
                + "file_name = ? WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement update = connection.prepareStatement(sql)) {
            update.setString(1, track.getTitle());
            update.setString(2, track.getArtist());
            update.setString(3, track.getAlbum());
            update.setLong(4, track.getDurationMs());
            update.setString(5, track.getFileName());
            update.setString(6, track.getLocation());
            update.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося оновити метадані треку", e);
        }
    }

    public void clearTrackServerId(String location) {
        if (location == null || location.isBlank()) {
            return;
        }

        String sql = "UPDATE tracks SET server_id = 0 WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement update = connection.prepareStatement(sql)) {
            update.setString(1, location);
            update.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося зберегти позначку синхронізації з сервером", e);
        }
    }

    public void updateTrackLocalOnly(String location, boolean localOnly) {
        if (location == null || location.isBlank()) {
            return;
        }

        String sql = "UPDATE tracks SET local_only = ? WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement update = connection.prepareStatement(sql)) {
            update.setInt(1, localOnly ? 1 : 0);
            update.setString(2, location);
            update.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося оновити позначку локального треку", e);
        }
    }

    public boolean isTrackLocationUsed(String location) {
        if (location == null || location.isBlank()) {
            return false;
        }

        String sql = "SELECT COUNT(*) FROM tracks WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement select = connection.prepareStatement(sql)) {
            select.setString(1, location);
            try (ResultSet resultSet = select.executeQuery()) {
                return resultSet.next() && resultSet.getInt(1) > 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося перевірити використання треку", e);
        }
    }

    public void removeTrack(String location) {
        if (location == null || location.isBlank()) {
            return;
        }

        String sql = "DELETE FROM tracks WHERE location = ?";
        try (Connection connection = connect();
             PreparedStatement delete = connection.prepareStatement(sql)) {
            delete.setString(1, location);
            delete.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося видалити трек з бази даних", e);
        }
    }

    public void saveTracks(long playlistId, List<Track> tracks) {
        if (tracks == null) {
            return;
        }

        try (Connection connection = connect()) {
            long defaultPlaylistId = findDefaultPlaylistId(connection);
            connection.setAutoCommit(false);

            try {
                try (PreparedStatement deleteLinks = connection.prepareStatement(
                        "DELETE FROM playlist_tracks WHERE playlist_id = ?")) {
                    deleteLinks.setLong(1, playlistId);
                    deleteLinks.executeUpdate();
                }

                int defaultPosition = nextTrackPosition(connection, defaultPlaylistId);

                try (PreparedStatement findTrack = connection.prepareStatement(
                        "SELECT id FROM tracks WHERE location = ? LIMIT 1");
                     PreparedStatement insertTrack = connection.prepareStatement(
                             "INSERT INTO tracks (title, artist, album, duration_ms, location, server_id, file_name, local_only, position) "
                                     + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                             Statement.RETURN_GENERATED_KEYS);
                     PreparedStatement insertLink = connection.prepareStatement(
                             "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position) "
                                     + "VALUES (?, ?, ?)");
                     PreparedStatement insertDefaultLink = connection.prepareStatement(
                             "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position) "
                                     + "VALUES (?, ?, ?)")) {
                    for (int i = 0; i < tracks.size(); i++) {
                        Track track = tracks.get(i);
                        long trackId = findTrackId(findTrack, track);
                        if (trackId < 0) {
                            trackId = insertTrack(insertTrack, track, i);
                        }

                        linkTrack(insertLink, playlistId, trackId, i);
                        if (playlistId != defaultPlaylistId
                                && linkTrack(insertDefaultLink, defaultPlaylistId, trackId, defaultPosition)) {
                            defaultPosition++;
                        }
                    }
                }

                if (playlistId == defaultPlaylistId) {
                    deleteTracksNotIn(connection, tracks);
                }
                deleteUnusedTracks(connection);
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося зберегти треки в базу даних", e);
        }
    }

    public void addTracksToPlaylist(long playlistId, List<Track> tracks) {
        if (tracks == null || tracks.isEmpty()) {
            return;
        }

        try (Connection connection = connect()) {
            long defaultPlaylistId = findDefaultPlaylistId(connection);
            connection.setAutoCommit(false);

            try {
                int targetPosition = nextTrackPosition(connection, playlistId);
                int defaultPosition = nextTrackPosition(connection, defaultPlaylistId);

                try (PreparedStatement findTrack = connection.prepareStatement(
                        "SELECT id FROM tracks WHERE location = ? LIMIT 1");
                     PreparedStatement insertTrack = connection.prepareStatement(
                             "INSERT INTO tracks (title, artist, album, duration_ms, location, server_id, file_name, local_only, position) "
                                     + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                             Statement.RETURN_GENERATED_KEYS);
                     PreparedStatement insertTargetLink = connection.prepareStatement(
                             "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position) "
                                     + "VALUES (?, ?, ?)");
                     PreparedStatement insertDefaultLink = connection.prepareStatement(
                             "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position) "
                                     + "VALUES (?, ?, ?)")) {
                    int trackPosition = 0;
                    for (Track track : tracks) {
                        long trackId = findTrackId(findTrack, track);
                        if (trackId < 0) {
                            trackId = insertTrack(insertTrack, track, trackPosition++);
                        }

                        if (playlistId != defaultPlaylistId
                                && linkTrack(insertDefaultLink, defaultPlaylistId, trackId, defaultPosition)) {
                            defaultPosition++;
                        }
                        if (linkTrack(insertTargetLink, playlistId, trackId, targetPosition)) {
                            targetPosition++;
                        }
                    }
                }

                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося додати треки до плейлиста", e);
        }
    }

    public void removeTracksFromPlaylist(long playlistId, List<Track> tracks) {
        if (tracks == null || tracks.isEmpty()) {
            return;
        }

        try (Connection connection = connect()) {
            connection.setAutoCommit(false);

            try (PreparedStatement deleteLink = connection.prepareStatement(
                    "DELETE FROM playlist_tracks WHERE playlist_id = ? "
                            + "AND track_id IN (SELECT id FROM tracks WHERE location = ?)")) {
                for (Track track : tracks) {
                    deleteLink.setLong(1, playlistId);
                    deleteLink.setString(2, track.getLocation());
                    deleteLink.executeUpdate();
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Не вдалося прибрати треки з плейлиста", e);
        }
    }

    private boolean linkTrack(PreparedStatement insertLink, long playlistId, long trackId, int position)
            throws SQLException {
        insertLink.setLong(1, playlistId);
        insertLink.setLong(2, trackId);
        insertLink.setInt(3, position);
        return insertLink.executeUpdate() > 0;
    }

    private void deleteTracksNotIn(Connection connection, List<Track> tracks) throws SQLException {
        if (tracks.isEmpty()) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("DELETE FROM tracks");
            }
            return;
        }

        StringBuilder sql = new StringBuilder("DELETE FROM tracks WHERE location NOT IN (");
        for (int i = 0; i < tracks.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append('?');
        }
        sql.append(')');

        try (PreparedStatement delete = connection.prepareStatement(sql.toString())) {
            for (int i = 0; i < tracks.size(); i++) {
                delete.setString(i + 1, tracks.get(i).getLocation());
            }
            delete.executeUpdate();
        }
    }

    private long findTrackId(PreparedStatement findTrack, Track track) throws SQLException {
        findTrack.setString(1, track.getLocation());
        try (ResultSet resultSet = findTrack.executeQuery()) {
            return resultSet.next() ? resultSet.getLong("id") : -1;
        }
    }

    private long insertTrack(PreparedStatement insertTrack, Track track, int position)
            throws SQLException {
        insertTrack.setString(1, track.getTitle());
        insertTrack.setString(2, track.getArtist());
        insertTrack.setString(3, track.getAlbum());
        insertTrack.setLong(4, track.getDurationMs());
        insertTrack.setString(5, track.getLocation());
        insertTrack.setLong(6, track.getServerId());
        insertTrack.setString(7, track.getFileName());
        insertTrack.setInt(8, track.isLocalOnly() ? 1 : 0);
        insertTrack.setInt(9, position);
        insertTrack.executeUpdate();

        try (ResultSet keys = insertTrack.getGeneratedKeys()) {
            keys.next();
            return keys.getLong(1);
        }
    }

    private boolean playlistExists(Connection connection, String name) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT id FROM playlists WHERE name = ?")) {
            select.setString(1, name);
            try (ResultSet resultSet = select.executeQuery()) {
                return resultSet.next();
            }
        }
    }

    private int nextPlaylistPosition(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COALESCE(MAX(position), -1) + 1 FROM playlists")) {
            resultSet.next();
            return resultSet.getInt(1);
        }
    }

    private int nextTrackPosition(Connection connection, long playlistId) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement(
                "SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_tracks WHERE playlist_id = ?")) {
            select.setLong(1, playlistId);
            try (ResultSet resultSet = select.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1);
            }
        }
    }

    private void deleteUnusedTracks(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(
                    "DELETE FROM tracks WHERE id NOT IN (SELECT track_id FROM playlist_tracks)");
        }
    }

    private Connection connect() throws SQLException {
        Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("PRAGMA foreign_keys = ON");
        }
        createTables(connection);
        ensureTrackColumns(connection);
        ensureDefaultPlaylist(connection);
        return connection;
    }

    private void ensureTrackColumns(Connection connection) throws SQLException {
        if (!hasColumn(connection, "tracks", "server_id")) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(
                        "ALTER TABLE tracks ADD COLUMN server_id INTEGER NOT NULL DEFAULT 0");
            }
        }

        if (!hasColumn(connection, "tracks", "file_name")) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("ALTER TABLE tracks ADD COLUMN file_name TEXT");
            }
        }

        if (!hasColumn(connection, "tracks", "local_only")) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate(
                        "ALTER TABLE tracks ADD COLUMN local_only INTEGER NOT NULL DEFAULT 0");
            }
        }
    }

    private boolean hasColumn(Connection connection, String table, String column)
            throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet columns = statement.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (columns.next()) {
                if (column.equalsIgnoreCase(columns.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    private void createTables(Connection connection) throws SQLException {
        String tracksSql = """
                CREATE TABLE IF NOT EXISTS tracks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT,
                    artist TEXT,
                    album TEXT,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    location TEXT NOT NULL,
                    server_id INTEGER NOT NULL DEFAULT 0,
                    file_name TEXT,
                    local_only INTEGER NOT NULL DEFAULT 0,
                    position INTEGER NOT NULL
                )
                """;
        String playlistsSql = """
                CREATE TABLE IF NOT EXISTS playlists (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    position INTEGER NOT NULL DEFAULT 0
                )
                """;
        String playlistTracksSql = """
                CREATE TABLE IF NOT EXISTS playlist_tracks (
                    playlist_id INTEGER NOT NULL,
                    track_id INTEGER NOT NULL,
                    position INTEGER NOT NULL,
                    PRIMARY KEY (playlist_id, track_id),
                    FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE,
                    FOREIGN KEY (track_id) REFERENCES tracks(id) ON DELETE CASCADE
                )
                """;
        String deletedPlaylistsSql = """
                CREATE TABLE IF NOT EXISTS deleted_playlists (
                    name TEXT PRIMARY KEY
                )
                """;

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate(tracksSql);
            statement.executeUpdate(playlistsSql);
            statement.executeUpdate(playlistTracksSql);
            statement.executeUpdate(deletedPlaylistsSql);
        }
    }

    private long findDefaultPlaylistId(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT id FROM playlists ORDER BY position, id LIMIT 1")) {
            if (resultSet.next()) {
                return resultSet.getLong("id");
            }
        }
        return insertDefaultPlaylist(connection);
    }

    private void ensureDefaultPlaylist(Connection connection) throws SQLException {
        long defaultPlaylistId = findDefaultPlaylistId(connection);

        String migrateSql = "INSERT OR IGNORE INTO playlist_tracks (playlist_id, track_id, position) "
                + "SELECT ?, id, position FROM tracks "
                + "WHERE id NOT IN (SELECT track_id FROM playlist_tracks)";
        try (PreparedStatement migrate = connection.prepareStatement(migrateSql)) {
            migrate.setLong(1, defaultPlaylistId);
            migrate.executeUpdate();
        }
    }

    private long insertDefaultPlaylist(Connection connection) throws SQLException {
        String sql = "INSERT INTO playlists (name, position) VALUES (?, 0)";
        try (PreparedStatement insert = connection.prepareStatement(
                sql, Statement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, DEFAULT_PLAYLIST_NAME);
            insert.executeUpdate();

            try (ResultSet keys = insert.getGeneratedKeys()) {
                keys.next();
                return keys.getLong(1);
            }
        }
    }
}
