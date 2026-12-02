package ua.kpi.musicplayer.viewmodel;

import ua.kpi.musicplayer.audio.engine.SimpleAudioPlayer;
import ua.kpi.musicplayer.audio.equalizer.Equalizer;
import ua.kpi.musicplayer.audio.queue.PlaybackQueue;
import ua.kpi.musicplayer.config.AppConfig;
import ua.kpi.musicplayer.model.Playlist;
import ua.kpi.musicplayer.model.RadioStation;
import ua.kpi.musicplayer.model.Track;
import ua.kpi.musicplayer.model.PlayerSnapshot;
import ua.kpi.musicplayer.repository.PlayerSnapshotStorage;
import ua.kpi.musicplayer.service.TrackCatalogService;
import ua.kpi.musicplayer.repository.TrackStorage;
import ua.kpi.musicplayer.radio.RadioBrowserClient;
import ua.kpi.musicplayer.sync.LibrarySyncService;
import ua.kpi.musicplayer.sync.PlaylistSyncClient;
import ua.kpi.musicplayer.sync.PlaylistSyncResult;
import ua.kpi.musicplayer.sync.TrackSyncClient;
import ua.kpi.musicplayer.sync.TrackSyncResult;
import ua.kpi.musicplayer.sync.TrackUploadResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class MusicPlayerViewModel {

    private static final int MAX_STREAM_RECONNECTS = 3;

    private final SimpleAudioPlayer player = new SimpleAudioPlayer();
    private final PlaybackQueue queue = new PlaybackQueue();
    private final TrackStorage storage;
    private final RadioBrowserClient radioBrowserClient = new RadioBrowserClient();
    private final List<PlayerStateListener> listeners = new CopyOnWriteArrayList<>();
    private final AppConfig config;
    private final PlayerSnapshotStorage snapshotStorage;
    private final TrackCatalogService.QueueAccess queueAccess;

    private final TrackCatalogService catalog;
    private LibrarySyncService syncService;

    private volatile String currentStreamUrl;
    private Consumer<Boolean> onTrackFinished;
    private Consumer<Throwable> onPlaybackError;
    private final Set<String> failedTrackLocations = new HashSet<>();
    private int streamReconnectAttempts;
    private volatile boolean streamRetryCancelled;
    private boolean handlingSynchronousPlay;
    private long activePlaylistId = -1;
    private long viewedPlaylistId = -1;
    private long defaultPlaylistId = -1;

    public MusicPlayerViewModel() {
        this(AppConfig.load(new String[0]));
    }

    public MusicPlayerViewModel(AppConfig config) {
        this.config = config;
        this.storage = new TrackStorage(config.dbPath());
        this.snapshotStorage = new PlayerSnapshotStorage(config.stateFile());
        this.queueAccess = new TrackCatalogService.QueueAccess() {
            @Override
            public List<Track> getTracks() {
                return queue.getTracks();
            }

            @Override
            public void removeTracks(List<Track> tracks) {
                queue.removeTracks(tracks);
            }

            @Override
            public void addTracks(List<Track> tracks) {
                queue.addTracks(tracks);
            }
        };

        catalog = new TrackCatalogService(storage, queueAccess);
        syncService = createSyncService();
        player.setOnTrackError(this::handlePlaybackError);
    }

    private LibrarySyncService createSyncService() {
        return new LibrarySyncService(storage, new TrackSyncClient(config.serverUrl()),
                new PlaylistSyncClient(config.serverUrl()), catalog, queueAccess,
                this::getDefaultPlaylistId, this::addTracksAndSave);
    }

    public String getServerUrl() {
        return config.serverUrl();
    }

    public void setServerUrl(String serverUrl) {
        config.updateServerUrl(serverUrl);
        syncService = createSyncService();
        notifyListeners();
    }

    public void addListener(PlayerStateListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public void removeListener(PlayerStateListener listener) {
        listeners.remove(listener);
    }

    public PlayerState getState() {
        return new PlayerState(
                queue.getCurrentTrack(),
                queue.getCurrentIndex(),
                player.isPlaying(),
                player.isPaused(),
                currentStreamUrl);
    }

    private void notifyListeners() {
        if (listeners.isEmpty()) {
            return;
        }

        PlayerState state = getState();
        for (PlayerStateListener listener : listeners) {
            listener.onStateChanged(state);
        }
    }

    public List<Track> loadSavedTracks() {
        long playlistId = ensureActivePlaylist();
        List<Track> savedTracks = storage.loadTracks(playlistId);
        queue.addTracks(savedTracks);
        if (viewedPlaylistId <= 0) {
            viewedPlaylistId = playlistId;
        }
        notifyListeners();
        return savedTracks;
    }

    public List<Playlist> loadPlaylists() {
        return storage.loadPlaylists();
    }

    public long getActivePlaylistId() {
        return ensureActivePlaylist();
    }

    public long getViewedPlaylistId() {
        if (viewedPlaylistId <= 0) {
            viewedPlaylistId = ensureActivePlaylist();
        }
        return viewedPlaylistId;
    }

    public List<Track> getViewedTracks() {
        long viewedId = getViewedPlaylistId();
        if (viewedId == ensureActivePlaylist()) {
            return queue.getTracks();
        }
        return storage.loadTracks(viewedId);
    }

    public long getDefaultPlaylistId() {
        if (defaultPlaylistId <= 0) {
            defaultPlaylistId = storage.getDefaultPlaylistId();
        }
        return defaultPlaylistId;
    }

    public boolean isDefaultPlaylist(long playlistId) {
        return playlistId == getDefaultPlaylistId();
    }

    public Playlist createPlaylist(String name) {
        Playlist playlist = storage.createPlaylist(name);
        notifyListeners();
        return playlist;
    }

    public void deletePlaylist(long playlistId) {
        if (playlistId <= 0) {
            return;
        }
        if (isDefaultPlaylist(playlistId)) {
            throw new IllegalStateException("Пункт «Усі треки» не можна видалити");
        }

        boolean activeDeleted = activePlaylistId == playlistId;
        Track current = activeDeleted ? queue.getCurrentTrack() : null;
        String deletedName = findPlaylistName(playlistId);

        storage.deletePlaylist(playlistId);
        if (deletedName != null) {
            storage.markPlaylistDeleted(deletedName);
            syncService.deleteRemotePlaylist(deletedName);
        }

        long defaultId = getDefaultPlaylistId();
        if (viewedPlaylistId == playlistId || viewedPlaylistId <= 0) {
            viewedPlaylistId = defaultId;
        }
        if (activeDeleted) {
            activePlaylistId = defaultId;
            List<Track> defaultTracks = storage.loadTracks(defaultId);
            queue.clear();
            queue.addTracks(defaultTracks);
            queue.setCurrentIndex(current == null ? -1 : defaultTracks.indexOf(current));
        }
        notifyListeners();
    }

    private String findPlaylistName(long playlistId) {
        for (Playlist playlist : storage.loadPlaylists()) {
            if (playlist.getId() == playlistId) {
                return playlist.getName();
            }
        }
        return null;
    }

    public void previewPlaylist(long playlistId) {
        if (playlistId <= 0) {
            return;
        }
        viewedPlaylistId = playlistId;
    }

    public void activateViewedPlaylist() {
        long viewedId = getViewedPlaylistId();
        if (viewedId == ensureActivePlaylist()) {
            return;
        }

        activePlaylistId = viewedId;
        queue.clear();
        queue.addTracks(storage.loadTracks(viewedId));
        queue.setCurrentIndex(-1);
    }

    private long ensureActivePlaylist() {
        if (activePlaylistId > 0) {
            return activePlaylistId;
        }

        activePlaylistId = storage.getDefaultPlaylistId();
        return activePlaylistId;
    }

    public void addTracksAndSave(List<Track> tracks) {
        if (tracks == null || tracks.isEmpty()) {
            return;
        }

        long defaultId = getDefaultPlaylistId();
        long activeId = ensureActivePlaylist();
        long targetId = getViewedPlaylistId();

        List<Track> candidates = new ArrayList<>(queue.getTracks());
        candidates.addAll(storage.loadTracks(defaultId));
        if (targetId != defaultId) {
            candidates.addAll(storage.loadTracks(targetId));
        }

        List<Track> pending = new ArrayList<>();
        for (Track track : tracks) {
            Track existing = catalog.findExistingTrack(candidates, track);
            if (existing == null) {
                pending.add(track);
                candidates.add(track);
                continue;
            }

            catalog.updateExistingTrack(existing, track);
            if (!catalog.containsSame(pending, existing) && !queue.getTracks().contains(existing)) {
                pending.add(existing);
            }
        }

        if (!pending.isEmpty()) {
            if (targetId == activeId) {
                queue.addTracks(pending);
            }
            storage.addTracksToPlaylist(defaultId, pending);
            if (targetId != defaultId) {
                storage.addTracksToPlaylist(targetId, pending);
            }
        }
        notifyListeners();
    }

    public void addTracksToPlaylist(long playlistId, List<Track> tracks) {
        if (playlistId <= 0 || tracks == null || tracks.isEmpty()) {
            return;
        }

        storage.addTracksToPlaylist(playlistId, tracks);
        notifyListeners();
    }

    public void moveTracksToPlaylist(long targetPlaylistId, List<Track> tracks) {
        if (targetPlaylistId <= 0 || tracks == null || tracks.isEmpty()) {
            return;
        }

        long sourcePlaylistId = getViewedPlaylistId();
        if (targetPlaylistId == sourcePlaylistId) {
            return;
        }

        storage.addTracksToPlaylist(targetPlaylistId, tracks);
        if (sourcePlaylistId != getDefaultPlaylistId()) {
            boolean currentRemoved = tracks.contains(queue.getCurrentTrack());
            storage.removeTracksFromPlaylist(sourcePlaylistId, tracks);
            if (sourcePlaylistId == ensureActivePlaylist()) {
                queue.removeTracks(tracks);
                if (currentRemoved) {
                    currentStreamUrl = null;
                    player.stop();
                }
            }
        }
        notifyListeners();
    }

    public void clearQueueAndSave() {
        boolean streamPlaying = currentStreamUrl != null;
        queue.clear();
        if (!streamPlaying) {
            player.stop();
        }
        storage.saveTracks(ensureActivePlaylist(), queue.getTracks());
        notifyListeners();
    }

    public Track removeTrackAt(int index) {
        boolean removeCurrent = index == queue.getCurrentIndex();
        Track removed = queue.removeAt(index);
        if (removed == null) {
            return null;
        }

        if (removeCurrent) {
            currentStreamUrl = null;
            player.stop();
        }

        storage.saveTracks(ensureActivePlaylist(), queue.getTracks());
        syncService.forgetServerLocation(removed.getLocation());
        syncService.deleteRemoteTrackAsync(removed);
        catalog.deleteUnusedCacheFile(removed);
        notifyListeners();
        return removed;
    }

    public Track playTrackAt(int index) {
        queue.select(index);
        return playCurrentTrack();
    }

    public Track playNext() {
        if (!queue.hasNext()) {
            return null;
        }
        queue.next();
        return playCurrentTrack();
    }

    public Track playPrevious() {
        if (!queue.hasPrevious()) {
            return null;
        }
        queue.previous();
        return playCurrentTrack();
    }

    private Track playCurrentTrack() {
        Track track = queue.getCurrentTrack();
        if (track == null) {
            return null;
        }
        currentStreamUrl = null;
        streamRetryCancelled = false;
        syncService.prepareTrackFile(track);
        try {
            startPlayer(track);
        } catch (RuntimeException e) {
            return recoverFromPlaybackError(track, e);
        }
        failedTrackLocations.clear();
        streamReconnectAttempts = 0;
        notifyListeners();
        return track;
    }

    private void startPlayer(Track track) {
        handlingSynchronousPlay = true;
        try {
            player.play(track);
        } finally {
            handlingSynchronousPlay = false;
        }
    }

    public boolean playStream(String url) {
        currentStreamUrl = null;
        streamRetryCancelled = false;
        if (url == null || url.isBlank()) {
            return false;
        }

        String streamUrl = url.trim();
        boolean started = player.playUrl(streamUrl);
        if (started) {
            currentStreamUrl = streamUrl;
            streamReconnectAttempts = 0;
        }
        notifyListeners();
        return started;
    }

    private Track recoverFromPlaybackError(Track failed, Throwable error) {
        markFailed(failed);
        notifyPlaybackError(error);

        int totalTracks = queue.getTracks().size();
        for (int attempt = 0; attempt < totalTracks; attempt++) {
            if (!queue.hasNext()) {
                break;
            }
            queue.next();
            Track candidate = queue.getCurrentTrack();
            if (candidate == null || isFailed(candidate)) {
                continue;
            }

            currentStreamUrl = null;
            syncService.prepareTrackFile(candidate);
            try {
                startPlayer(candidate);
            } catch (RuntimeException nextError) {
                markFailed(candidate);
                notifyPlaybackError(nextError);
                continue;
            }

            failedTrackLocations.clear();
            streamReconnectAttempts = 0;
            notifyListeners();
            return candidate;
        }

        player.stop();
        currentStreamUrl = null;
        notifyPlaybackError(new IllegalStateException(
                "Не вдалося відтворити жодного треку з черги — можливо, всі файли пошкоджені"));
        notifyListeners();
        return null;
    }

    private void handlePlaybackError(Throwable error) {
        if (handlingSynchronousPlay) {
            return;
        }
        String streamUrl = currentStreamUrl;
        if (streamUrl != null) {
            currentStreamUrl = null;
            notifyPlaybackError(error);

            if (streamRetryCancelled || streamReconnectAttempts >= MAX_STREAM_RECONNECTS) {
                player.stop();
                notifyPlaybackError(new IllegalStateException(
                        "Не вдалося відновити потік після " + MAX_STREAM_RECONNECTS + " спроб"));
                notifyListeners();
                return;
            }

            int attempt = ++streamReconnectAttempts;
            notifyPlaybackError(new IllegalStateException(
                    "Повторне підключення до потоку (" + attempt + "/" + MAX_STREAM_RECONNECTS + ")..."));

            CompletableFuture.runAsync(() -> {
                if (streamRetryCancelled) {
                    return;
                }
                try {
                    if (player.playUrl(streamUrl)) {
                        currentStreamUrl = streamUrl;
                        streamReconnectAttempts = 0;
                        notifyListeners();
                    } else {
                        handlePlaybackError(new IllegalStateException("Потік не відновився"));
                    }
                } catch (RuntimeException retryError) {
                    handlePlaybackError(retryError);
                }
            });
            return;
        }

        recoverFromPlaybackError(queue.getCurrentTrack(), error);
    }

    private void markFailed(Track track) {
        if (track != null && track.getLocation() != null) {
            failedTrackLocations.add(track.getLocation());
        }
    }

    private boolean isFailed(Track track) {
        return track != null
                && track.getLocation() != null
                && failedTrackLocations.contains(track.getLocation());
    }

    private void notifyPlaybackError(Throwable error) {
        Consumer<Throwable> handler = onPlaybackError;
        if (handler != null && error != null) {
            handler.accept(error);
        }
    }

    public String getCurrentStreamUrl() {
        return currentStreamUrl;
    }

    public void togglePause() {
        player.togglePause();
        notifyListeners();
    }

    public boolean isPlaying() {
        return player.isPlaying();
    }

    public boolean isPaused() {
        return player.isPaused();
    }

    public void stop() {
        currentStreamUrl = null;
        streamRetryCancelled = true;
        streamReconnectAttempts = 0;
        failedTrackLocations.clear();
        player.stop();
        notifyListeners();
    }

    public void setOnTrackFinished(Consumer<Boolean> onTrackFinished) {
        this.onTrackFinished = onTrackFinished;
        player.setOnTrackFinished(this::handleTrackFinished);
    }

    public void setOnPlaybackError(Consumer<Throwable> onPlaybackError) {
        this.onPlaybackError = onPlaybackError;
    }

    private void handleTrackFinished() {
        boolean streamFinished = currentStreamUrl != null;
        currentStreamUrl = null;

        if (!streamFinished) {
            try {
                playNext();
            } catch (RuntimeException ignored) {
                // Завершення все одно передаємо в UI
            }
        }

        Consumer<Boolean> callback = onTrackFinished;
        if (callback != null) {
            callback.accept(streamFinished);
        }
        notifyListeners();
    }

    public List<Track> getTracks() {
        return queue.getTracks();
    }

    public Track getCurrentTrack() {
        return queue.getCurrentTrack();
    }

    public int getCurrentIndex() {
        return queue.getCurrentIndex();
    }

    public void setVolume(float volume) {
        player.setVolume(volume);
    }

    public float getVolume() {
        return player.getVolume();
    }

    public PlaybackQueue.RepeatMode getRepeatMode() {
        return queue.getRepeatMode();
    }

    public PlaybackQueue.RepeatMode cycleRepeatMode() {
        PlaybackQueue.RepeatMode mode = queue.cycleRepeatMode();
        notifyListeners();
        return mode;
    }

    public boolean isShuffle() {
        return queue.isShuffle();
    }

    public void toggleShuffle() {
        queue.toggleShuffle();
        notifyListeners();
    }

    public void applyEqualizerPreset(Equalizer.Preset preset) {
        player.getEqualizer().applyPreset(preset);
    }

    public void resetEqualizer() {
        player.getEqualizer().reset();
    }

    public float getBandGainDb(int band) {
        return player.getEqualizer().getBandGainDb(band);
    }

    public boolean setBandGainDb(int band, float gainDb) {
        return player.getEqualizer().setBandGainDb(band, gainDb);
    }

    public void saveSession() {
        try {
            snapshotStorage.save(createSnapshot());
        } catch (RuntimeException e) {
            System.err.println("[STATE] Не вдалося створити знімок стану: " + e.getMessage());
        }
    }

    public Optional<PlayerSnapshot> loadSession() {
        return snapshotStorage.load();
    }

    public PlayerSnapshot createSnapshot() {
        float[] bands = new float[Equalizer.BAND_COUNT];
        for (int band = 0; band < bands.length; band++) {
            bands[band] = player.getEqualizer().getBandGainDb(band);
        }
        return new PlayerSnapshot(
                getActivePlaylistId(),
                queue.getCurrentIndex(),
                queue.getRepeatMode(),
                queue.isShuffle(),
                player.getVolume(),
                bands,
                player.getPositionSeconds());
    }

    public void restoreFromSnapshot(PlayerSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }

        long savedPlaylistId = snapshot.getActivePlaylistId();
        if (savedPlaylistId > 0 && playlistExists(savedPlaylistId)) {
            activePlaylistId = savedPlaylistId;
            viewedPlaylistId = savedPlaylistId;
            queue.clear();
            queue.addTracks(storage.loadTracks(savedPlaylistId));
        }

        queue.setCurrentIndex(snapshot.getCurrentIndex());
        queue.setRepeatMode(snapshot.getRepeatMode());
        queue.setShuffle(snapshot.isShuffle());
        player.setVolume(snapshot.getVolume());

        float[] bands = snapshot.getEqualizerBands();
        for (int band = 0; band < Equalizer.BAND_COUNT && band < bands.length; band++) {
            player.getEqualizer().setBandGainDb(band, bands[band]);
        }

        player.preparePosition(
                queue.getCurrentTrack(),
                queue.getCurrentIndex() == snapshot.getCurrentIndex()
                        ? snapshot.getPositionSeconds()
                        : 0);
        notifyListeners();
    }

    private boolean playlistExists(long playlistId) {
        for (Playlist playlist : storage.loadPlaylists()) {
            if (playlist.getId() == playlistId) {
                return true;
            }
        }
        return false;
    }

    public double getCurrentPositionSeconds() {
        if (currentStreamUrl != null) {
            return 0;
        }
        return player.getPositionSeconds();
    }

    public double getDurationSeconds() {
        if (currentStreamUrl != null) {
            return 0;
        }

        double duration = player.getDurationSeconds();
        if (duration > 0) {
            return duration;
        }

        Track track = queue.getCurrentTrack();
        return track == null ? 0 : track.getDurationMs() / 1000.0;
    }

    public boolean canSeek() {
        return currentStreamUrl == null && player.canSeek();
    }

    public void seekToSeconds(double seconds) {
        player.seekToSeconds(seconds);
    }

    public List<RadioStation> searchStations(String query) {
        return radioBrowserClient.search(query);
    }

    public PlaylistSyncResult synchronizePlaylists() {
        return syncService.synchronizePlaylists();
    }

    public TrackSyncResult synchronizeTracks() {
        return syncService.synchronizeTracks();
    }

    public TrackUploadResult uploadUnsyncedTracks() {
        return syncService.uploadUnsyncedTracks();
    }

    public long uploadTrackFile(Track track) {
        return syncService.uploadTrackFile(track);
    }

    public void deleteTrackFromServer(Track track) {
        syncService.deleteTrackFromServer(track);
    }
}
