package ua.kpi.musicplayer.persistence;

import ua.kpi.musicplayer.audio.metadata.AudioMetadataReader;
import ua.kpi.musicplayer.model.Track;
import ua.kpi.musicplayer.persistence.repository.TrackStorage;
import ua.kpi.musicplayer.sync.TrackSyncClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class TrackCatalogService {

    public interface QueueAccess {

        List<Track> getTracks();

        void removeTracks(List<Track> tracks);

        void addTracks(List<Track> tracks);
    }

    private final TrackStorage storage;
    private final QueueAccess queue;

    public TrackCatalogService(TrackStorage storage, QueueAccess queue) {
        this.storage = storage;
        this.queue = queue;
    }

    public Track findExistingTrack(List<Track> candidates, Track track) {
        for (Track candidate : candidates) {
            if (isSameTrack(candidate, track)) {
                return candidate;
            }
        }
        return null;
    }

    public boolean containsSame(List<Track> tracks, Track target) {
        for (Track track : tracks) {
            if (track == target) {
                return true;
            }
        }
        return false;
    }

    public void updateExistingTrack(Track existing, Track track) {
        String oldLocation = existing.getLocation();
        String newLocation = track.getLocation();

        existing.setLocation(newLocation);
        existing.setLocalOnly(false);
        if (hasText(track.getTitle())) {
            existing.setTitle(track.getTitle());
        }
        if (hasText(track.getArtist())) {
            existing.setArtist(track.getArtist());
        }
        if (hasText(track.getAlbum())) {
            existing.setAlbum(track.getAlbum());
        }
        if (track.getDurationMs() > 0) {
            existing.setDurationMs(track.getDurationMs());
        }
        if (track.getServerId() > 0) {
            existing.setServerId(track.getServerId());
        }

        for (Track queued : queue.getTracks()) {
            if (queued == existing || oldLocation == null
                    || !oldLocation.equals(queued.getLocation())) {
                continue;
            }
            queued.setLocation(newLocation);
            queued.setLocalOnly(false);
            queued.setServerId(existing.getServerId());
        }

        if (oldLocation != null && !oldLocation.equals(newLocation)) {
            storage.updateTrackLocation(oldLocation, newLocation);
        }
        storage.updateTrackLocalOnly(newLocation, false);
        if (existing.getServerId() > 0) {
            storage.updateTrackServerId(newLocation, existing.getServerId());
        }
        storage.updateTrackMetadata(existing);
    }

    public Track findMatchingTrack(List<Track> tracks, Track track) {
        if (track.getServerId() > 0) {
            for (Track candidate : tracks) {
                if (candidate.getServerId() == track.getServerId()) {
                    return candidate;
                }
            }
        }

        int index = tracks.indexOf(track);
        if (index >= 0) {
            return tracks.get(index);
        }

        String fileName = normalizedFileNameOf(track);
        if (!fileName.isEmpty()) {
            for (Track candidate : tracks) {
                if (fileName.equals(normalizedFileNameOf(candidate))) {
                    return candidate;
                }
            }
        }
        return null;
    }

    public boolean isSameTrack(Track first, Track second) {
        if (first == null || second == null) {
            return false;
        }

        String firstLocation = first.getLocation();
        if (hasText(firstLocation) && firstLocation.equals(second.getLocation())) {
            return true;
        }

        String firstFileName = normalizedFileNameOf(first);
        String secondFileName = normalizedFileNameOf(second);
        if (!firstFileName.isEmpty() && firstFileName.equalsIgnoreCase(secondFileName)) {
            return true;
        }

        return hasText(first.getTitle())
                && hasText(second.getTitle())
                && first.getDurationMs() > 0
                && second.getDurationMs() > 0
                && first.getTitle().trim().equalsIgnoreCase(second.getTitle().trim())
                && artistOf(first).equalsIgnoreCase(artistOf(second))
                && durationSecondsOf(first) == durationSecondsOf(second);
    }

    public boolean needsMetadata(Track track) {
        if (track == null) {
            return false;
        }
        return !hasText(track.getArtist())
                || isUnknownArtist(track.getArtist())
                || !hasText(track.getTitle())
                || Track.hasTimestampPrefix(track.getTitle())
                || track.getDurationMs() <= 0;
    }

    public void applyMetadataFromFile(Track track) {
        if (track == null) {
            return;
        }
        Path file = localPath(track.getLocation());
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }

        Track metadata = AudioMetadataReader.read(file.toFile());
        if (hasText(metadata.getTitle())) {
            track.setTitle(metadata.getTitle());
        }
        if (hasText(metadata.getArtist())) {
            track.setArtist(metadata.getArtist());
        }
        if (hasText(metadata.getAlbum())) {
            track.setAlbum(metadata.getAlbum());
        }
        if (metadata.getDurationMs() > 0) {
            track.setDurationMs(metadata.getDurationMs());
        }

        if (Track.hasTimestampPrefix(track.getTitle())) {
            track.setTitle(Track.normalizeFileName(track.getTitle()));
        }
    }

    public void applyFallbackTitle(Track track) {
        if (track == null || hasText(track.getTitle())) {
            return;
        }

        String name = track.getFileName();
        if (!hasText(name)) {
            name = track.getLocation();
        }
        String title = Track.normalizeFileName(name);
        if (!title.isEmpty()) {
            track.setTitle(title);
        }
    }

    public List<Track> removeDuplicateLocalTracks(List<Track> localTracks) {
        List<Track> remaining = new ArrayList<>();
        for (Track track : localTracks) {
            if (track.getServerId() <= 0) {
                Track server = findServerDuplicate(track, localTracks);
                if (server != null && mergeLocalDuplicate(track, server)) {
                    continue;
                }
            }
            remaining.add(track);
        }
        return remaining;
    }

    public void deleteUnusedCacheFile(Track track) {
        String location = track.getLocation();
        if (!TrackSyncClient.isCacheFile(location) || storage.isTrackLocationUsed(location)) {
            return;
        }

        Path file = localPath(location);
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Файл зайнятий або вже видалений — кеш лишається на диску
        }
    }

    public boolean hasLocalFile(Track track) {
        return track != null && isLocalFile(track.getLocation());
    }

    public boolean isLocalFile(String location) {
        Path file = localPath(location);
        return file != null && Files.isRegularFile(file);
    }

    public Path localPath(String location) {
        if (location == null || location.isBlank()) {
            return null;
        }
        try {
            return Path.of(location);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private Track findServerDuplicate(Track track, List<Track> tracks) {
        for (Track candidate : tracks) {
            if (candidate != track && candidate.getServerId() > 0
                    && isSameTrack(track, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean mergeLocalDuplicate(Track local, Track server) {
        String localLocation = local.getLocation();
        String serverLocation = server.getLocation();
        if (!hasText(localLocation) || localLocation.equals(serverLocation)) {
            return false;
        }

        boolean localQueued = queue.getTracks().contains(local);
        boolean serverQueued = queue.getTracks().contains(server);
        queue.removeTracks(List.of(local));
        storage.removeTrack(localLocation);
        storage.updateTrackLocation(serverLocation, localLocation);
        server.setLocation(localLocation);
        for (Track queued : queue.getTracks()) {
            if (queued != server && serverLocation != null
                    && serverLocation.equals(queued.getLocation())) {
                queued.setLocation(localLocation);
            }
        }
        if (localQueued && !serverQueued) {
            queue.addTracks(List.of(server));
        }
        return true;
    }

    private static String normalizedFileNameOf(Track track) {
        if (track == null) {
            return "";
        }
        if (track.getFileName() != null && !track.getFileName().isBlank()) {
            return Track.normalizeFileName(track.getFileName());
        }
        return Track.normalizeFileName(track.getLocation());
    }

    private static String artistOf(Track track) {
        return track.getArtist() == null ? "" : track.getArtist().trim();
    }

    private static long durationSecondsOf(Track track) {
        return Math.max(0, Math.round(track.getDurationMs() / 1000.0));
    }

    private static boolean isUnknownArtist(String artist) {
        if (!hasText(artist)) {
            return true;
        }
        String value = artist.trim();
        return value.equalsIgnoreCase("unknown artist")
                || value.equalsIgnoreCase("unknown")
                || value.equalsIgnoreCase("невідомий виконавець");
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
