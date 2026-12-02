package ua.kpi.musicplayer.view.component;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import ua.kpi.musicplayer.audio.queue.PlaybackQueue;
import ua.kpi.musicplayer.model.Track;
import ua.kpi.musicplayer.view.MainViewContext;
import ua.kpi.musicplayer.viewmodel.MusicPlayerViewModel;
import ua.kpi.musicplayer.viewmodel.PlayerState;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public class PlayerControlBar extends VBox {

    private static final int BAR_WIDTH = 32;

    private final MainViewContext context;
    private final MusicPlayerViewModel viewModel;

    private final Label nowPlayingLabel = new Label("Нічого не відтворюється");
    private final Label progressBarLabel = new Label();
    private final Label timeLabel = new Label("00:00 / 00:00");
    private final Label volumeValueLabel = new Label();
    private final Button prevButton = new Button("[|<]");
    private final Button playPauseButton = new Button("[>]");
    private final Button stopButton = new Button("[■]");
    private final Button nextButton = new Button("[>|]");
    private final Button repeatButton = new Button();
    private final Button shuffleButton = new Button();
    private final Slider volumeSlider;

    private double seekableDuration;

    public PlayerControlBar(MainViewContext context, MusicPlayerViewModel viewModel) {
        this.context = context;
        this.viewModel = viewModel;

        getStyleClass().add("tui-panel-content");
        setSpacing(6);

        volumeSlider = new Slider(0, 100, viewModel.getVolume() * 100);
        volumeSlider.setPrefWidth(140);
        volumeValueLabel.getStyleClass().add("muted-label");
        volumeValueLabel.setMinWidth(44);
        volumeValueLabel.setText(Math.round(viewModel.getVolume() * 100) + "%");
        volumeSlider.valueProperty().addListener((observable, oldValue, newValue) -> {
            viewModel.setVolume(newValue.floatValue() / 100.0f);
            volumeValueLabel.setText(Math.round(newValue.doubleValue()) + "%");
        });

        prevButton.setOnAction(event -> playPrevious());
        playPauseButton.setOnAction(event -> togglePlayPause());
        stopButton.setOnAction(event -> stopPlayback());
        nextButton.setOnAction(event -> playNext());
        repeatButton.setOnAction(event -> {
            viewModel.cycleRepeatMode();
            updateModeControls();
            context.setStatus(viewModel.getRepeatMode() == PlaybackQueue.RepeatMode.OFF
                    ? "Повтор вимкнено"
                    : "Повтор: " + repeatModeText() + " — перемішування вимкнено");
        });
        shuffleButton.setOnAction(event -> {
            viewModel.toggleShuffle();
            updateModeControls();
            context.setStatus(viewModel.isShuffle()
                    ? "Перемішування увімкнено — повтор вимкнено"
                    : "Перемішування вимкнено");
        });

        progressBarLabel.getStyleClass().add("progress-bar-text");
        progressBarLabel.setCursor(Cursor.HAND);
        progressBarLabel.setOnMouseClicked(event -> seekByProgressBar(event.getX()));

        nowPlayingLabel.getStyleClass().add("now-playing");
        HBox.setHgrow(nowPlayingLabel, Priority.ALWAYS);

        Label volumeTitle = new Label("[VOL]");
        volumeTitle.getStyleClass().add("muted-label");
        volumeValueLabel.setAlignment(Pos.CENTER_RIGHT);
        HBox volumeBox = new HBox(8, volumeTitle, volumeSlider, volumeValueLabel);
        volumeBox.setAlignment(Pos.CENTER_RIGHT);

        HBox infoRow = new HBox(12, nowPlayingLabel, volumeBox);
        infoRow.setAlignment(Pos.CENTER_LEFT);

        timeLabel.getStyleClass().add("time-label");
        Region controlSpacer = new Region();
        HBox.setHgrow(controlSpacer, Priority.ALWAYS);
        HBox controlsRow = new HBox(6, prevButton, playPauseButton, stopButton, nextButton,
                repeatButton, shuffleButton, controlSpacer, progressBarLabel, timeLabel);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        getChildren().setAll(infoRow, controlsRow);
    }

    public void updateFromState(PlayerState state) {
        playPauseButton.setText(state.isPlaying() && !state.isPaused() ? "[||]" : "[>]");
        context.libraryPane().refreshTable();
        updateSeekControls();
    }

    public void updateSeekControls() {
        if (viewModel.getCurrentStreamUrl() != null) {
            seekableDuration = 0;
            progressBarLabel.setText("[" + "·".repeat(BAR_WIDTH) + "]");
            timeLabel.setText("ПОТІК / LIVE");
            return;
        }

        double duration = viewModel.getDurationSeconds();
        double position = viewModel.getCurrentPositionSeconds();
        seekableDuration = viewModel.canSeek() && duration > 0 ? duration : 0;

        progressBarLabel.setText(progressBarText(position, duration));
        timeLabel.setText(ViewSupport.formatDuration(Math.round(position * 1000)) + " / "
                + ViewSupport.formatDuration(Math.round(duration * 1000)));
    }

    public void updateModeControls() {
        repeatButton.setText("[Повтор: " + repeatModeText() + "]");
        shuffleButton.setText("[Зміш: " + (viewModel.isShuffle() ? "увімк" : "вимк") + "]");
        markModeButton(repeatButton, viewModel.getRepeatMode() != PlaybackQueue.RepeatMode.OFF);
        markModeButton(shuffleButton, viewModel.isShuffle());
    }

    public void updateNowPlayingFromQueue() {
        Track current = viewModel.getCurrentTrack();
        nowPlayingLabel.setText(current == null ? "Нічого не відтворюється" : "♪ " + current);
        playPauseButton.setText("[>]");
    }

    public void resetNowPlaying() {
        nowPlayingLabel.setText("Нічого не відтворюється");
        playPauseButton.setText("[>]");
    }

    public void showStreamPlaying(String detail) {
        nowPlayingLabel.setText("♪ " + (detail == null ? "Інтернет-потік" : detail));
    }

    public void syncVolumeFromViewModel() {
        volumeSlider.setValue(viewModel.getVolume() * 100);
    }

    public void playFromLibrary() {
        List<Track> tracks = viewModel.getViewedTracks();
        if (tracks.isEmpty()) {
            context.setStatus("Спочатку додайте аудіофайли");
            return;
        }

        int selectedIndex = context.libraryPane().selectedTrackIndex();
        if (selectedIndex >= 0) {
            playTrack(selectedIndex);
            return;
        }

        int index = isViewingActivePlaylist() ? viewModel.getCurrentIndex() : 0;
        playTrack(Math.max(0, index));
    }

    public void playTrack(int index) {
        context.setStatus("Завантаження треку...");
        playPauseButton.setDisable(true);

        CompletableFuture.supplyAsync(() -> {
            viewModel.activateViewedPlaylist();
            return viewModel.playTrackAt(index);
        }).whenComplete((track, error) -> Platform.runLater(() -> {
            playPauseButton.setDisable(false);

            if (error != null) {
                context.setStatus("Помилка: " + ViewSupport.errorMessage(error));
                return;
            }
            if (track == null) {
                context.setStatus("Спочатку оберіть треки");
                return;
            }

            showPlayingTrack(track);
            playPauseButton.setText(viewModel.isPlaying() && !viewModel.isPaused() ? "[||]" : "[>]");
        }));
    }

    public void stopPlayback() {
        viewModel.stop();
        resetNowPlaying();
        context.radioPane().setStreamStatus("зупинено", null);
        context.setStatus("Зупинено");
        updateSeekControls();
    }

    public void onTrackFinished(boolean streamFinished) {
        playPauseButton.setText("[>]");
        if (streamFinished) {
            context.radioPane().setStreamStatus("завершено", null);
            context.setStatus("Потік завершено");
            updateSeekControls();
            return;
        }

        Track track = viewModel.getCurrentTrack();
        if (viewModel.isPlaying() && track != null) {
            showPlayingTrack(track);
        } else {
            context.setStatus("Відтворення завершено");
            context.libraryPane().refreshTable();
        }
        updateSeekControls();
    }

    public void onPlaybackError(Throwable error) {
        if (error != null) {
            context.setStatus("Помилка відтворення: " + ViewSupport.errorMessage(error));
        }
        playPauseButton.setText("[>]");
        updateSeekControls();
    }

    private void playNext() {
        try {
            Track track = viewModel.playNext();
            if (track == null) {
                context.setStatus("Наступного треку немає");
                return;
            }
            showPlayingTrack(track);
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void playPrevious() {
        try {
            Track track = viewModel.playPrevious();
            if (track == null) {
                context.setStatus("Попереднього треку немає");
                return;
            }
            showPlayingTrack(track);
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void togglePlayPause() {
        if (viewModel.isPaused()) {
            viewModel.togglePause();
            context.setStatus("Продовжено");
        } else if (viewModel.isPlaying()) {
            viewModel.togglePause();
            context.setStatus("Пауза");
        } else {
            playFromLibrary();
        }
    }

    private void showPlayingTrack(Track track) {
        nowPlayingLabel.setText("♪ " + track);
        context.setStatus("Грає: " + track);
        if (isViewingActivePlaylist()) {
            context.libraryPane().selectCurrentRow();
        }
        context.libraryPane().refreshTable();
        updateSeekControls();
    }

    private void seekByProgressBar(double clickX) {
        if (seekableDuration <= 0 || !viewModel.canSeek() || progressBarLabel.getWidth() <= 0) {
            return;
        }

        double fraction = clickX / progressBarLabel.getWidth();
        fraction = Math.max(0, Math.min(1, fraction));
        try {
            viewModel.seekToSeconds(fraction * seekableDuration);
        } catch (RuntimeException e) {
            context.setStatus("Помилка перемотування: " + e.getMessage());
        }
        updateSeekControls();
    }

    private static String progressBarText(double position, double duration) {
        int filled = duration > 0 ? (int) Math.round(position / duration * BAR_WIDTH) : 0;
        filled = Math.max(0, Math.min(BAR_WIDTH, filled));
        StringBuilder bar = new StringBuilder("[");
        bar.append("█".repeat(filled));
        bar.append("░".repeat(BAR_WIDTH - filled));
        return bar.append("]").toString();
    }

    private boolean isViewingActivePlaylist() {
        return viewModel.getViewedPlaylistId() == viewModel.getActivePlaylistId();
    }

    private static void markModeButton(Button button, boolean active) {
        button.getStyleClass().remove("mode-button-active");
        if (active) {
            button.getStyleClass().add("mode-button-active");
        }
    }

    private String repeatModeText() {
        switch (viewModel.getRepeatMode()) {
            case ALL:
                return "усі";
            case ONE:
                return "один";
            default:
                return "вимк.";
        }
    }
}
