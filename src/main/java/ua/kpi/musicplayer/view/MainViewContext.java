package ua.kpi.musicplayer.view;

import ua.kpi.musicplayer.view.component.EqualizerPane;
import ua.kpi.musicplayer.view.component.LibraryPane;
import ua.kpi.musicplayer.view.component.PlayerControlBar;
import ua.kpi.musicplayer.view.component.RadioPane;

public interface MainViewContext {

    void setStatus(String text);

    void runBackgroundSync(boolean manual);

    String stylesheetUrl();

    LibraryPane libraryPane();

    RadioPane radioPane();

    PlayerControlBar playerControlBar();

    EqualizerPane equalizerPane();
}
