package ua.kpi.musicplayer.audio.queue;

import ua.kpi.musicplayer.model.Track;

public interface TrackCursor {

    boolean hasNext();

    Track next();

    boolean hasPrevious();

    Track previous();
}
