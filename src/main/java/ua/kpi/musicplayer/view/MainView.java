package ua.kpi.musicplayer.view;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import ua.kpi.musicplayer.model.Track;
import ua.kpi.musicplayer.sync.PlaylistSyncResult;
import ua.kpi.musicplayer.sync.TrackSyncResult;
import ua.kpi.musicplayer.view.component.EqualizerPane;
import ua.kpi.musicplayer.view.component.LibraryPane;
import ua.kpi.musicplayer.view.component.PlayerControlBar;
import ua.kpi.musicplayer.view.component.RadioPane;
import ua.kpi.musicplayer.view.component.ViewSupport;
import ua.kpi.musicplayer.viewmodel.MusicPlayerViewModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class MainView extends BorderPane implements MainViewContext {

    private final MusicPlayerViewModel viewModel;

    private final ToggleButton libraryTab = new ToggleButton("[1] Бібліотека");
    private final ToggleButton radioTab = new ToggleButton("[2] Радіо");
    private final ToggleButton equalizerTab = new ToggleButton("[3] Еквалайзер");
    private final Button serverIndicator = new Button("Сервер: офлайн");
    private final Button themeButton = new Button("[Тема: світла]");
    private final Button serverSettingsButton = new Button("[Адреса]");

    private final LibraryPane libraryPane;
    private final RadioPane radioPane;
    private final EqualizerPane equalizerPane;
    private final PlayerControlBar playerControlBar;

    private final Label statusLine = new Label();
    private final StackPane pageStack = new StackPane();
    private final Timeline seekTimeline =
            new Timeline(new KeyFrame(Duration.millis(500), event -> onTimelineTick()));

    private List<javafx.scene.Node> pages;
    private String statusText = "Готово";
    private int blinkTick;
    private int activeTab;
    private boolean syncRunning;
    private boolean lightTheme = true;
    private String currentStylesheet = "styles-light.css";

    public MainView(MusicPlayerViewModel viewModel) {
        this.viewModel = viewModel;

        getStyleClass().add("main-root");

        ToggleGroup navigation = new ToggleGroup();
        libraryTab.setToggleGroup(navigation);
        radioTab.setToggleGroup(navigation);
        equalizerTab.setToggleGroup(navigation);
        libraryTab.getStyleClass().add("tab-button");
        radioTab.getStyleClass().add("tab-button");
        equalizerTab.getStyleClass().add("tab-button");
        libraryTab.setOnAction(event -> showPage(0));
        radioTab.setOnAction(event -> showPage(1));
        equalizerTab.setOnAction(event -> showPage(2));
        libraryTab.setSelected(true);

        serverIndicator.getStyleClass().addAll("srv-indicator", "srv-offline");
        serverIndicator.setOnAction(event -> runBackgroundSync(true));
        themeButton.getStyleClass().add("tab-button");
        themeButton.setOnAction(event -> toggleTheme());
        serverSettingsButton.getStyleClass().add("tab-button");
        serverSettingsButton.setOnAction(event -> openServerSettings());

        libraryPane = new LibraryPane(this, viewModel);
        radioPane = new RadioPane(this, viewModel);
        equalizerPane = new EqualizerPane(this, viewModel);
        playerControlBar = new PlayerControlBar(this, viewModel);

        pages = List.of(libraryPane, radioPane, equalizerPane);
        pageStack.getStyleClass().add("page-stack");
        pageStack.getChildren().add(libraryPane);

        setTop(createHeader());
        setCenter(pageStack);
        setBottom(createBottomPane());

        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (getScene() == null || getScene().getFocusOwner() instanceof TextInputControl) {
                return;
            }
            switch (event.getCode()) {
                case DIGIT1, NUMPAD1 -> showPage(0);
                case DIGIT2, NUMPAD2 -> showPage(1);
                case DIGIT3, NUMPAD3 -> showPage(2);
                default -> {
                    return;
                }
            }
            event.consume();
        });

        viewModel.setOnTrackFinished(streamFinished ->
                Platform.runLater(() -> playerControlBar.onTrackFinished(streamFinished)));
        viewModel.addListener(state ->
                Platform.runLater(() -> playerControlBar.updateFromState(state)));
        viewModel.setOnPlaybackError(error ->
                Platform.runLater(() -> playerControlBar.onPlaybackError(error)));

        loadSavedTracks();
        playerControlBar.updateModeControls();
        playerControlBar.updateSeekControls();
        seekTimeline.setCycleCount(Timeline.INDEFINITE);
        seekTimeline.play();
        runBackgroundSync(false);
    }

    @Override
    public void setStatus(String text) {
        statusText = text == null ? "" : text;
        renderStatusLine();
    }

    @Override
    public void runBackgroundSync(boolean manual) {
        if (syncRunning) {
            if (manual) {
                setStatus("Оновлення з сервера вже триває");
            }
            return;
        }

        syncRunning = true;
        serverIndicator.setDisable(true);
        setServerIndicator("Синхронізація...", "srv-busy");
        setStatus(manual ? "Оновлення з сервера..." : "Синхронізація з сервером...");

        CompletableFuture.supplyAsync(() -> {
            TrackSyncResult tracks = null;
            try {
                tracks = viewModel.synchronizeTracks();
            } catch (RuntimeException ignored) {
            }
            PlaylistSyncResult playlists = viewModel.synchronizePlaylists();
            return new SyncOutcome(playlists, tracks);
        }).whenComplete((outcome, error) -> Platform.runLater(() -> {
            syncRunning = false;
            serverIndicator.setDisable(false);
            if (error != null) {
                setServerIndicator("Сервер: офлайн", "srv-offline");
                setStatus("Сервер недоступний — працюємо локально");
                return;
            }

            boolean online = outcome.tracks() != null || outcome.playlists().isServerAvailable();
            setServerIndicator(online ? "Сервер: онлайн" : "Сервер: офлайн",
                    online ? "srv-online" : "srv-offline");

            libraryPane.refreshPlaylists();
            libraryPane.refreshRows(true);
            setStatus(syncSummary(outcome));
        }));
    }

    @Override
    public LibraryPane libraryPane() {
        return libraryPane;
    }

    @Override
    public RadioPane radioPane() {
        return radioPane;
    }

    @Override
    public PlayerControlBar playerControlBar() {
        return playerControlBar;
    }

    @Override
    public EqualizerPane equalizerPane() {
        return equalizerPane;
    }

    public void saveSnapshot() {
        viewModel.saveSession();
    }

    @Override
    public String stylesheetUrl() {
        return ViewSupport.stylesheetUrl(currentStylesheet);
    }

    private void toggleTheme() {
        lightTheme = !lightTheme;
        currentStylesheet = lightTheme ? "styles-light.css" : "styles.css";
        themeButton.setText(lightTheme ? "[Тема: світла]" : "[Тема: темна]");
        applyTheme();
    }

    private void applyTheme() {
        Scene scene = getScene();
        if (scene == null) {
            return;
        }
        scene.setFill(Color.web(lightTheme ? "#FFFFFF" : "#0d1117"));
        scene.getStylesheets().setAll(stylesheetUrl());
    }

    private void openServerSettings() {
        TextInputDialog dialog = new TextInputDialog(viewModel.getServerUrl());
        dialog.setTitle("Адреса сервера");
        dialog.setHeaderText("Вкажіть URL медіасервера, наприклад http://localhost:8080");
        dialog.setContentText("URL:");
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.getDialogPane().getStylesheets().add(stylesheetUrl());

        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty()) {
            return;
        }

        try {
            viewModel.setServerUrl(result.get());
            setStatus("Адресу сервера змінено: " + viewModel.getServerUrl());
            runBackgroundSync(true);
        } catch (RuntimeException e) {
            setStatus("Некоректна адреса сервера: " + e.getMessage());
        }
    }

    private HBox createHeader() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(8, libraryTab, radioTab, equalizerTab,
                spacer, themeButton, serverSettingsButton, serverIndicator);
        header.getStyleClass().add("header");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private VBox createBottomPane() {
        StackPane playerPanel = ViewSupport.createPanel("[Плеєр]", playerControlBar);
        VBox bottom = new VBox(playerPanel, createStatusBar());
        bottom.setPadding(new Insets(0, 10, 0, 10));
        return bottom;
    }

    private HBox createStatusBar() {
        Label prompt = new Label(">");
        prompt.getStyleClass().add("status-prompt");
        statusLine.getStyleClass().add("status-text");
        statusLine.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(statusLine, Priority.ALWAYS);
        HBox bar = new HBox(6, prompt, statusLine);
        bar.getStyleClass().add("status-bar");
        return bar;
    }

    private void showPage(int index) {
        if (index == activeTab) {
            return;
        }
        activeTab = index;
        libraryTab.setSelected(index == 0);
        radioTab.setSelected(index == 1);
        equalizerTab.setSelected(index == 2);
        pageStack.getChildren().setAll(pages.get(index));
    }

    private void onTimelineTick() {
        playerControlBar.updateSeekControls();
        blinkTick++;
        renderStatusLine();
    }

    private void renderStatusLine() {
        statusLine.setText(statusText + (blinkTick % 2 == 0 ? "█" : " "));
    }

    private void loadSavedTracks() {
        try {
            List<Track> savedTracks = viewModel.loadSavedTracks();
            restoreSavedSnapshot();
            libraryPane.refreshPlaylists();
            libraryPane.refreshRows(true);
            playerControlBar.updateNowPlayingFromQueue();
            setStatus("Бібліотека: " + savedTracks.size() + " треків");
        } catch (RuntimeException e) {
            setStatus("Помилка завантаження: " + e.getMessage());
        }
    }

    private void restoreSavedSnapshot() {
        viewModel.loadSession().ifPresent(snapshot -> {
            try {
                viewModel.restoreFromSnapshot(snapshot);
                playerControlBar.syncVolumeFromViewModel();
                playerControlBar.updateModeControls();
                equalizerPane.updateControls();
                playerControlBar.updateSeekControls();
            } catch (RuntimeException ignored) {
                // Пошкоджений стан не повинен заважати запуску плеєра
            }
        });
    }

    private void setServerIndicator(String text, String styleClass) {
        serverIndicator.getStyleClass().removeAll("srv-online", "srv-offline", "srv-busy");
        serverIndicator.getStyleClass().add(styleClass);
        serverIndicator.setText(text);
    }

    private record SyncOutcome(PlaylistSyncResult playlists, TrackSyncResult tracks) {
    }

    private static String syncSummary(SyncOutcome outcome) {
        TrackSyncResult tracks = outcome.tracks();
        PlaylistSyncResult playlists = outcome.playlists();

        if (tracks == null && !playlists.isServerAvailable()) {
            return "Сервер недоступний — працюємо локально";
        }

        List<String> parts = new ArrayList<>();
        if (tracks == null) {
            parts.add("треки не синхронізовано");
        } else {
            addCount(parts, "надіслано треків", tracks.getUploaded());
            addCount(parts, "отримано треків", tracks.getDownloaded());
            addCount(parts, "немає на сервері", tracks.getCleared());
            addCount(parts, "з помилкою", tracks.getFailed());
        }

        if (playlists.isServerAvailable()) {
            addCount(parts, "надіслано плейлистів", playlists.getUploaded());
            addCount(parts, "створено плейлистів", playlists.getDownloaded());
        } else {
            parts.add("плейлисти не синхронізовано");
        }

        return parts.isEmpty()
                ? "Синхронізовано — без змін"
                : "Синхронізовано: " + String.join("; ", parts);
    }

    private static void addCount(List<String> parts, String label, int count) {
        if (count > 0) {
            parts.add(label + ": " + count);
        }
    }
}
