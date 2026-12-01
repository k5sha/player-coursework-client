package ua.kpi.musicplayer.sync;

import ua.kpi.musicplayer.model.Playlist;
import ua.kpi.musicplayer.model.Track;
import ua.kpi.musicplayer.persistence.TrackCatalogService;
import ua.kpi.musicplayer.persistence.repository.TrackStorage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public class LibrarySyncService {

    private final TrackStorage storage;
    private final TrackSyncClient syncClient;
    private final PlaylistSyncClient playlistSyncClient;
    private final TrackCatalogService catalog;
    private final TrackCatalogService.QueueAccess queue;
    private final LongSupplier defaultPlaylistId;
    private final Consumer<List<Track>> addDownloadedTracks;
    private final Map<String, String> serverLocationByLocal = new HashMap<>();

    public LibrarySyncService(TrackStorage storage,
                              TrackSyncClient syncClient,
                              PlaylistSyncClient playlistSyncClient,
                              TrackCatalogService catalog,
                              TrackCatalogService.QueueAccess queue,
                              LongSupplier defaultPlaylistId,
                              Consumer<List<Track>> addDownloadedTracks) {
        this.storage = storage;
        this.syncClient = syncClient;
        this.playlistSyncClient = playlistSyncClient;
        this.catalog = catalog;
        this.queue = queue;
        this.defaultPlaylistId = defaultPlaylistId;
        this.addDownloadedTracks = addDownloadedTracks;
    }

    public PlaylistSyncResult synchronizePlaylists() {
        try {
            List<PlaylistSyncClient.RemotePlaylist> remotePlaylists =
                    playlistSyncClient.fetchPlaylists();
            List<Playlist> localPlaylists = storage.loadPlaylists();
            Set<String> deletedNames = storage.getDeletedPlaylistNames();

            int downloaded = 0;
            for (PlaylistSyncClient.RemotePlaylist remote : remotePlaylists) {
                if (deletedNames.contains(remote.getName())) {
                    try {
                        syncClient.deletePlaylist(remote.getName());
                        storage.unmarkPlaylistDeleted(remote.getName());
                        deletedNames.remove(remote.getName());
                    } catch (RuntimeException ignored) {
                        // Не вдалося видалити на сервері — спробуємо під час наступної синхронізації
                    }
                    continue;
                }

                Playlist local = findPlaylistByName(localPlaylists, remote.getName());
                if (local == null) {
                    local = storage.createPlaylist(remote.getName());
                    localPlaylists.add(local);
                    downloaded++;
                }

                List<String> knownLocations = locationsOf(local.getId());
                List<Track> missingTracks = new ArrayList<>();
                for (String remoteLocation : remote.getLocations()) {
                    String location = localLocationOf(remoteLocation, knownLocations);
                    if (location == null || location.isBlank()
                            || knownLocations.contains(location)) {
                        continue;
                    }
                    if (!serverLocationByLocal.containsValue(remoteLocation)
                            && !catalog.isLocalFile(location)) {
                        continue;
                    }
                    missingTracks.add(new Track(null, null, 0, location));
                    knownLocations.add(location);
                }
                if (!missingTracks.isEmpty()) {
                    storage.addTracksToPlaylist(local.getId(), missingTracks);
                }
            }

            int uploaded = 0;
            for (Playlist playlist : localPlaylists) {
                List<String> locations = serverLocationsOf(playlist.getId());
                if (!sameLocations(remoteLocationsOf(remotePlaylists, playlist.getName()), locations)) {
                    playlistSyncClient.uploadPlaylist(playlist.getName(), locations);
                    uploaded++;
                }
            }

            return new PlaylistSyncResult(uploaded, downloaded, true);
        } catch (RuntimeException e) {
            return PlaylistSyncResult.unavailable();
        }
    }

    public TrackSyncResult synchronizeTracks() {
        List<Track> remoteTracks = syncClient.fetchTracks();
        List<Track> localTracks = catalog.removeDuplicateLocalTracks(
                storage.loadTracks(defaultPlaylistId.getAsLong()));
        serverLocationByLocal.clear();

        Map<String, Track> queuedByLocation = new HashMap<>();
        for (Track queued : queue.getTracks()) {
            if (queued.getLocation() != null) {
                queuedByLocation.put(queued.getLocation(), queued);
            }
        }

        Set<Long> remoteServerIds = new HashSet<>();
        for (Track remote : remoteTracks) {
            if (remote.getServerId() > 0) {
                remoteServerIds.add(remote.getServerId());
            }
        }

        int cleared = 0;
        for (Track track : localTracks) {
            if (track.getServerId() > 0 && !remoteServerIds.contains(track.getServerId())) {
                track.setServerId(0);
                track.setLocalOnly(true);
                storage.clearTrackServerId(track.getLocation());
                storage.updateTrackLocalOnly(track.getLocation(), true);
                copyToQueued(queuedByLocation, track.getLocation(), track);
                cleared++;
            }
        }

        int uploaded = 0;
        int failed = 0;
        for (Track track : localTracks) {
            Track remote = catalog.findMatchingTrack(remoteTracks, track);
            if (remote == null) {
                if (track.isLocalOnly()) {
                    continue;
                }
                String localLocation = track.getLocation();
                try {
                    uploadTrackFile(track);
                    uploaded++;
                    copyToQueued(queuedByLocation, localLocation, track);
                } catch (RuntimeException e) {
                    failed++;
                }
                continue;
            }

            String localLocation = track.getLocation();
            String serverLocation = remote.getLocation();
            track.setServerId(remote.getServerId());
            if (hasText(remote.getFileName())) {
                track.setFileName(remote.getFileName());
            }
            storage.updateTrackServerId(track.getLocation(), track.getServerId());
            prepareTrackFile(track);

            if (catalog.needsMetadata(remote) || catalog.needsMetadata(track)) {
                catalog.applyMetadataFromFile(track);
            }
            storage.updateTrackMetadata(track);

            rememberServerLocation(track, serverLocation);
            copyToQueued(queuedByLocation, localLocation, track);
        }

        List<Track> downloadedTracks = new ArrayList<>();
        Set<Long> handledRemoteIds = new HashSet<>();
        for (Track remote : remoteTracks) {
            if (remote.getServerId() <= 0 || !handledRemoteIds.add(remote.getServerId())
                    || catalog.findMatchingTrack(localTracks, remote) != null) {
                continue;
            }

            String serverLocation = remote.getLocation();
            prepareTrackFile(remote);
            if (!catalog.hasLocalFile(remote)) {
                continue;
            }

            if (catalog.needsMetadata(remote)) {
                catalog.applyMetadataFromFile(remote);
            }
            catalog.applyFallbackTitle(remote);
            rememberServerLocation(remote, serverLocation);
            downloadedTracks.add(remote);
        }

        if (!downloadedTracks.isEmpty()) {
            addDownloadedTracks.accept(downloadedTracks);
        }

        return new TrackSyncResult(uploaded, downloadedTracks.size(), cleared, failed);
    }

    public TrackUploadResult uploadUnsyncedTracks() {
        List<Track> tracks = new ArrayList<>(queue.getTracks());
        boolean serverAvailable = true;
        int cleared = 0;
        try {
            cleared = clearMissingServerIds(tracks);
        } catch (RuntimeException e) {
            // Сервер недоступний — позначки не звірено, завантаження неможливе
            serverAvailable = false;
        }

        if (!serverAvailable) {
            return new TrackUploadResult(0, 0, 0, 0, false);
        }

        int uploaded = 0;
        int skipped = 0;
        int failed = 0;

        for (Track track : tracks) {
            if (track.getServerId() > 0 || track.isLocalOnly()) {
                skipped++;
                continue;
            }

            try {
                uploadTrackFile(track);
                uploaded++;
            } catch (RuntimeException e) {
                failed++;
            }
        }

        return new TrackUploadResult(uploaded, skipped, cleared, failed, serverAvailable);
    }

    public long uploadTrackFile(Track track) {
        if (track == null) {
            throw new IllegalArgumentException("Трек не вибрано");
        }

        prepareTrackFile(track);
        Path file = catalog.localPath(track.getLocation());
        if (file == null || !Files.isRegularFile(file)) {
            throw new IllegalStateException("Локальний файл треку не знайдено");
        }

        int durationSeconds = (int) Math.max(0, Math.round(track.getDurationMs() / 1000.0));
        Track uploaded = syncClient.uploadTrackFile(
                file, track.getTitle(), track.getArtist(), track.getAlbum(), durationSeconds);
        track.setServerId(uploaded.getServerId());
        track.setFileName(uploaded.getFileName());
        track.setLocalOnly(false);
        storage.updateTrackServerId(track.getLocation(), uploaded.getServerId());
        storage.updateTrackLocalOnly(track.getLocation(), false);
        rememberServerLocation(track, uploaded.getLocation());
        return uploaded.getServerId();
    }

    public void deleteTrackFromServer(Track track) {
        if (track == null || track.getServerId() <= 0) {
            throw new IllegalArgumentException("Трек не завантажено на сервер");
        }

        syncClient.deleteTrack(track.getServerId());
        markTrackLocal(track);
    }

    public void prepareTrackFile(Track track) {
        String location = track.getLocation();
        if (catalog.hasLocalFile(track)) {
            return;
        }
        if (track.getServerId() <= 0) {
            return;
        }

        String nameHint = track.getFileName();
        if (nameHint == null || nameHint.isBlank()) {
            nameHint = location;
        }

        try {
            Path downloaded = syncClient.downloadTrackFile(track.getServerId(), nameHint);
            track.setLocation(downloaded.toString());
            if (location != null && !location.isBlank()) {
                storage.updateTrackLocation(location, downloaded.toString());
            }
        } catch (RuntimeException ignored) {
            // Сервер недоступний — трек лишається зі старим шляхом
        }
    }

    public void deleteRemoteTrackAsync(Track track) {
        if (track == null || track.getServerId() <= 0) {
            return;
        }

        long serverId = track.getServerId();
        CompletableFuture.runAsync(() -> {
            try {
                syncClient.deleteTrack(serverId);
            } catch (RuntimeException ignored) {
                // Сервер недоступний або трек уже видалено — локальне видалення вже виконано
            }
        });
    }

    public void deleteRemotePlaylist(String name) {
        CompletableFuture.runAsync(() -> {
            try {
                syncClient.deletePlaylist(name);
                storage.unmarkPlaylistDeleted(name);
            } catch (RuntimeException ignored) {
                // Сервер недоступний — назва лишається в deleted_playlists до синхронізації
            }
        });
    }

    public void forgetServerLocation(String location) {
        serverLocationByLocal.remove(location);
    }

    private List<String> locationsOf(long playlistId) {
        List<String> locations = new ArrayList<>();
        for (Track track : storage.loadTracks(playlistId)) {
            String location = track.getLocation();
            if (location != null && !location.isBlank() && !locations.contains(location)) {
                locations.add(location);
            }
        }
        return locations;
    }

    private List<String> serverLocationsOf(long playlistId) {
        List<String> locations = new ArrayList<>();
        for (String localLocation : locationsOf(playlistId)) {
            String serverLocation = serverLocationByLocal.getOrDefault(localLocation, localLocation);
            if (!locations.contains(serverLocation)) {
                locations.add(serverLocation);
            }
        }
        return locations;
    }

    private String localLocationOf(String serverLocation, List<String> preferredLocations) {
        if (preferredLocations.contains(serverLocation)) {
            return serverLocation;
        }

        String found = null;
        for (Map.Entry<String, String> entry : serverLocationByLocal.entrySet()) {
            if (!entry.getValue().equals(serverLocation)) {
                continue;
            }
            if (preferredLocations.contains(entry.getKey())) {
                return entry.getKey();
            }
            if (found == null) {
                found = entry.getKey();
            }
        }
        return found == null ? serverLocation : found;
    }

    private void rememberServerLocation(Track track, String serverLocation) {
        if (track == null || serverLocation == null || serverLocation.isBlank()
                || track.getLocation() == null || track.getLocation().isBlank()) {
            return;
        }
        serverLocationByLocal.put(track.getLocation(), serverLocation);
    }

    private int clearMissingServerIds(List<Track> tracks) {
        Set<Long> remoteServerIds = new HashSet<>();
        for (Track remote : syncClient.fetchTracks()) {
            if (remote.getServerId() > 0) {
                remoteServerIds.add(remote.getServerId());
            }
        }

        int cleared = 0;
        Set<String> clearedLocations = new HashSet<>();
        for (Track track : tracks) {
            if (track.getServerId() <= 0 || remoteServerIds.contains(track.getServerId())) {
                continue;
            }

            track.setServerId(0);
            String location = track.getLocation();
            if (location != null && !location.isBlank() && clearedLocations.add(location)) {
                storage.clearTrackServerId(location);
            }
            cleared++;
        }
        return cleared;
    }

    private void markTrackLocal(Track track) {
        String location = track.getLocation();
        serverLocationByLocal.remove(location);

        track.setServerId(0);
        track.setLocalOnly(true);
        for (Track queued : queue.getTracks()) {
            if (queued != track && location != null && location.equals(queued.getLocation())) {
                queued.setServerId(0);
                queued.setLocalOnly(true);
            }
        }

        storage.clearTrackServerId(location);
        storage.updateTrackLocalOnly(location, true);
    }

    private static void copyToQueued(Map<String, Track> queuedByLocation,
                                     String location, Track source) {
        if (location == null) {
            return;
        }
        Track queued = queuedByLocation.get(location);
        if (queued == null) {
            return;
        }
        queued.setServerId(source.getServerId());
        queued.setLocalOnly(source.isLocalOnly());
        queued.setFileName(source.getFileName());
        queued.setLocation(source.getLocation());
        queued.setTitle(source.getTitle());
        queued.setArtist(source.getArtist());
        queued.setAlbum(source.getAlbum());
        queued.setDurationMs(source.getDurationMs());
    }

    private static List<String> remoteLocationsOf(
            List<PlaylistSyncClient.RemotePlaylist> playlists, String name) {
        for (PlaylistSyncClient.RemotePlaylist remote : playlists) {
            if (remote.getName().equals(name)) {
                return remote.getLocations();
            }
        }
        return null;
    }

    private static boolean sameLocations(List<String> serverLocations, List<String> localLocations) {
        if (serverLocations == null) {
            return false;
        }
        return new HashSet<>(serverLocations).equals(new HashSet<>(localLocations));
    }

    private static Playlist findPlaylistByName(List<Playlist> playlists, String name) {
        for (Playlist playlist : playlists) {
            if (playlist.getName().equals(name)) {
                return playlist;
            }
        }
        return null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
