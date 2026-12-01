package ua.kpi.musicplayer.view.component;

import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ua.kpi.musicplayer.model.MediaInfoFormatter;
import ua.kpi.musicplayer.model.RadioStation;
import ua.kpi.musicplayer.model.MediaSummaryFormatter;
import ua.kpi.musicplayer.view.MainViewContext;
import ua.kpi.musicplayer.viewmodel.MusicPlayerViewModel;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public class RadioPane extends VBox {

    private final MainViewContext context;
    private final MusicPlayerViewModel viewModel;
    private final MediaInfoFormatter mediaInfoFormatter = new MediaSummaryFormatter();

    private final ListView<RadioStation> stationList = new ListView<>();
    private final TextField stationSearchField = new TextField();
    private final TextField streamUrlField = new TextField();
    private final Label stationDetailsLabel = new Label();
    private final Label streamStatusLabel = new Label();
    private final Button searchButton = new Button("[Пошук]");
    private final Button connectButton = new Button("[Підключити]");

    private long streamRequest;

    public RadioPane(MainViewContext context, MusicPlayerViewModel viewModel) {
        this.context = context;
        this.viewModel = viewModel;

        ViewSupport.configureDetailsLabel(stationDetailsLabel);

        stationSearchField.setPromptText("Станція або тег");
        stationList.getItems().setAll(presetStations());
        stationList.setPlaceholder(new Label("Немає станцій"));
        stationList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(RadioStation station, boolean empty) {
                super.updateItem(station, empty);
                setText(empty || station == null ? null : station.toString());
            }
        });
        stationList.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, station) -> {
            showStationDetails(station);
            if (station != null && ViewSupport.hasText(station.getPlaybackUrl())) {
                streamUrlField.setText(station.getPlaybackUrl());
            }
        });
        stationList.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                playSelectedStation();
            }
        });

        streamStatusLabel.getStyleClass().add("media-details");
        streamStatusLabel.setWrapText(true);
        setStreamStatus("зупинено", null);

        buildPage();
    }

    public void setStreamStatus(String state, String detail) {
        streamStatusLabel.setText("СТАТУС: " + state
                + "\nURL: " + (detail == null || detail.isBlank() ? "-" : detail));
    }

    private void buildPage() {
        searchButton.setOnAction(event -> searchStations());
        stationSearchField.setOnAction(event -> searchStations());
        Button presetsButton = new Button("[Пресети]");
        presetsButton.setOnAction(event -> showPresetStations());
        HBox searchRow = new HBox(8, stationSearchField, searchButton, presetsButton);
        HBox.setHgrow(stationSearchField, Priority.ALWAYS);

        VBox.setVgrow(stationList, Priority.ALWAYS);
        VBox stationsContent = new VBox(6, searchRow, stationList, stationDetailsLabel);
        stationsContent.getStyleClass().add("tui-panel-content");
        StackPane stationsPanel = ViewSupport.createPanel("[Радіо]", stationsContent);
        VBox.setVgrow(stationsPanel, Priority.ALWAYS);

        streamUrlField.setPromptText("http://.../stream");
        connectButton.getStyleClass().add("accent-button");
        connectButton.setOnAction(event -> playStream(streamUrlField.getText(), null));
        Button stopStreamButton = new Button("[Стоп]");
        stopStreamButton.setOnAction(event -> context.playerControlBar().stopPlayback());
        HBox streamRow = new HBox(8, streamUrlField, connectButton, stopStreamButton);
        HBox.setHgrow(streamUrlField, Priority.ALWAYS);

        VBox streamContent = new VBox(6, streamRow, streamStatusLabel);
        streamContent.getStyleClass().add("tui-panel-content");
        StackPane streamPanel = ViewSupport.createPanel("[Потік]", streamContent);

        getStyleClass().add("page");
        getChildren().setAll(stationsPanel, streamPanel);
        setSpacing(10);
    }

    private void playSelectedStation() {
        RadioStation station = stationList.getSelectionModel().getSelectedItem();
        if (station == null) {
            context.setStatus("Оберіть станцію зі списку");
            return;
        }

        String url = station.getPlaybackUrl();
        if (!ViewSupport.hasText(url)) {
            context.setStatus("У станції немає URL потоку");
            return;
        }

        streamUrlField.setText(url);
        playStream(url, stationName(station));
    }

    private void showPresetStations() {
        stationList.getItems().setAll(presetStations());
        showStationDetails(null);
        context.setStatus("Показано пресети станцій");
    }

    private void searchStations() {
        String query = stationSearchField.getText();
        if (!ViewSupport.hasText(query)) {
            context.setStatus("Введіть назву або тег");
            return;
        }

        searchButton.setDisable(true);
        context.setStatus("Пошук станцій...");
        CompletableFuture.supplyAsync(() -> viewModel.searchStations(query))
                .whenComplete((stations, error) -> Platform.runLater(() -> {
                    searchButton.setDisable(false);
                    if (error != null) {
                        context.setStatus("Помилка: " + ViewSupport.errorMessage(error));
                        return;
                    }

                    stationList.getItems().setAll(stations);
                    showStationDetails(null);
                    context.setStatus(stations.isEmpty()
                            ? "Станцій не знайдено"
                            : "Знайдено станцій: " + stations.size());
                }));
    }

    private void playStream(String url, String detail) {
        if (!ViewSupport.hasText(url)) {
            context.setStatus("Введіть адресу потоку");
            return;
        }

        String streamUrl = url.trim();
        long request = ++streamRequest;
        connectButton.setDisable(true);
        context.setStatus("Підключення до потоку...");

        CompletableFuture.supplyAsync(() -> viewModel.playStream(streamUrl))
                .whenComplete((started, error) -> Platform.runLater(() -> {
                    if (request != streamRequest) {
                        return;
                    }

                    connectButton.setDisable(false);
                    context.playerControlBar().updateSeekControls();

                    if (error != null) {
                        setStreamStatus("помилка", streamUrl);
                        context.setStatus("Помилка потоку: " + ViewSupport.errorMessage(error));
                        return;
                    }
                    if (!Boolean.TRUE.equals(started)) {
                        setStreamStatus("не підключено", streamUrl);
                        context.setStatus("Не вдалося підключити потік");
                        return;
                    }

                    context.playerControlBar().showStreamPlaying(detail);
                    setStreamStatus("підключено", streamUrl);
                    context.setStatus("Потік підключено");
                }));
    }

    private void showStationDetails(RadioStation station) {
        if (station == null) {
            ViewSupport.hideDetails(stationDetailsLabel);
            return;
        }
        ViewSupport.setDetailsText(stationDetailsLabel, stationDetails(station));
    }

    private String stationDetails(RadioStation station) {
        String full = station.formatWith(mediaInfoFormatter);
        int separator = full.indexOf(" | ");
        return separator >= 0 ? full.substring(separator + 3).trim() : "";
    }

    private static String stationName(RadioStation station) {
        return ViewSupport.hasText(station.getName()) ? station.getName().trim() : "Без назви";
    }

    private static List<RadioStation> presetStations() {
        return List.of(
                presetStation("SomaFM Groove Salad", "https://ice1.somafm.com/groovesalad-128-mp3"),
                presetStation("SomaFM Drone Zone", "https://ice1.somafm.com/dronezone-128-mp3"),
                presetStation("SomaFM DEF CON", "https://ice1.somafm.com/defcon-128-mp3"),
                presetStation("FIP", "https://icecast.radiofrance.fr/fip-midfi.mp3"),
                presetStation("Radio Paradise", "https://stream.radioparadise.com/mp3-128"));
    }

    private static RadioStation presetStation(String name, String url) {
        RadioStation station = new RadioStation();
        station.setName(name);
        station.setUrl(url);
        station.setUrlResolved(url);
        return station;
    }
}
