package ua.kpi.musicplayer.audio.queue;

import org.junit.jupiter.api.Test;
import ua.kpi.musicplayer.model.Track;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueueTrackCursorTest {

    private static Track track(String location) {
        return new Track("Title", "Artist", 1000, location);
    }

    @Test
    void shuffleWithSingleTrackLoopsInsteadOfStopping() {
        List<Track> tracks = List.of(track("one.mp3"));
        QueueTrackCursor cursor = new QueueTrackCursor(
                tracks, 0, PlaybackQueue.RepeatMode.OFF, true, new Random(1));

        assertTrue(cursor.hasNext());
        assertSame(tracks.get(0), cursor.next());
        assertEquals(0, cursor.getCurrentIndex());
        assertTrue(cursor.hasNext());
    }

    @Test
    void repeatOneKeepsTheSameIndex() {
        List<Track> tracks = List.of(track("one.mp3"), track("two.mp3"));
        QueueTrackCursor cursor = new QueueTrackCursor(
                tracks, 0, PlaybackQueue.RepeatMode.ONE, false, new Random(1));

        assertTrue(cursor.hasNext());
        assertSame(tracks.get(0), cursor.next());
        assertEquals(0, cursor.getCurrentIndex());
    }

    @Test
    void repeatOffStopsAtTheEnd() {
        List<Track> tracks = List.of(track("one.mp3"), track("two.mp3"));
        QueueTrackCursor cursor = new QueueTrackCursor(
                tracks, 1, PlaybackQueue.RepeatMode.OFF, false, new Random(1));

        assertFalse(cursor.hasNext());
    }
}
