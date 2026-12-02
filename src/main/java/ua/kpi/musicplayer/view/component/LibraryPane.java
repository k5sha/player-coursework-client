package ua.kpi.musicplayer.view.component;

import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import ua.kpi.musicplayer.audio.metadata.AudioMetadataReader;
import ua.kpi.musicplayer.model.MediaInfoFormatter;
import ua.kpi.musicplayer.model.Playlist;
import ua.kpi.musicplayer.model.Track;
import ua.kpi.musicplayer.sync.TrackSyncClient;
import ua.kpi.musicplayer.model.MediaSummaryFormatter;
import ua.kpi.musicplayer.view.MainViewContext;
import ua.kpi.musicplayer.viewmodel.MusicPlayerViewModel;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;

public class LibraryPane extends VBox {

    private static final Set<String> SUPPORTED_AUDIO_EXTENSIONS =
            Set.of("mp3", "wav", "flac", "ogg", "aiff", "aif", "au");

    private final MainViewContext context;
    private final MusicPlayerViewModel viewModel;
    private final MediaInfoFormatter mediaInfoFormatter = new MediaSummaryFormatter();

    private final ListView<Playlist> playlistList = new ListView<>();
    private final TableView<IndexedTrack> trackTable = new TableView<>();
    private final TextField filterField = new TextField();
    private final Label selectionLabel = new Label();
    private final Label trackDetailsLabel = new Label();
    private final Button addPlaylistButton = new Button("+");
    private final Button deletePlaylistButton = new Button("-");
    private final Button addFolderButton = new Button("+ Додати папку");

    private boolean updatingPlaylistSelection;
    private int contextTrackIndex = -1;

    public LibraryPane(MainViewContext context, MusicPlayerViewModel viewModel) {
        this.context = context;
        this.viewModel = viewModel;

        addPlaylistButton.setPrefWidth(44);
        deletePlaylistButton.setPrefWidth(44);
        addPlaylistButton.setTooltip(new Tooltip("Створити плейлист"));
        deletePlaylistButton.setTooltip(new Tooltip("Видалити плейлист"));
        addPlaylistButton.setOnAction(event -> createPlaylist());
        deletePlaylistButton.setOnAction(event -> deletePlaylist());

        playlistList.setPlaceholder(new Label("Немає плейлистів"));
        playlistList.getSelectionModel().selectedItemProperty().addListener(
                (observable, oldValue, selected) -> {
                    updatePlaylistControls();
                    switchPlaylist(selected);
                });
        playlistList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Playlist playlist, boolean empty) {
                super.updateItem(playlist, empty);
                getStyleClass().remove("default-playlist");
                if (empty || playlist == null) {
                    setText(null);
                } else {
                    setText(playlistDisplayName(playlist));
                    if (viewModel.isDefaultPlaylist(playlist.getId())) {
                        getStyleClass().add("default-playlist");
                    }
                }
            }
        });

        filterField.setPromptText("Фільтр / пошук...");
        filterField.textProperty().addListener(
                (observable, oldValue, newValue) -> refreshRows(false));

        configureTrackTable();
        trackTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        trackTable.getSelectionModel().getSelectedItems().addListener(
                (ListChangeListener<IndexedTrack>) change -> updateSelectionInfo());

        ViewSupport.configureDetailsLabel(trackDetailsLabel);

        buildPage();
    }

    public void refreshPlaylists() {
        List<Playlist> playlists = viewModel.loadPlaylists();
        long viewedId = viewModel.getViewedPlaylistId();
        int viewedIndex = 0;

        updatingPlaylistSelection = true;
        try {
            playlistList.getItems().setAll(playlists);
            for (int index = 0; index < playlists.size(); index++) {
                if (playlists.get(index).getId() == viewedId) {
                    viewedIndex = index;
                    break;
                }
            }
            playlistList.getSelectionModel().select(viewedIndex);
        } finally {
            updatingPlaylistSelection = false;
        }
        updatePlaylistControls();
    }

    public void refreshRows(boolean selectCurrent) {
        String query = filterField.getText() == null
                ? "" : filterField.getText().trim().toLowerCase();
        List<Track> tracks = viewModel.getViewedTracks();

        List<IndexedTrack> rows = new ArrayList<>();
        for (int index = 0; index < tracks.size(); index++) {
            Track track = tracks.get(index);
            if (query.isEmpty() || trackMatches(track, query)) {
                rows.add(new IndexedTrack(index, track));
            }
        }
        trackTable.getItems().setAll(rows);

        if (selectCurrent && isViewingActivePlaylist() && !rows.isEmpty()) {
            selectCurrentRow();
        }
        trackTable.refresh();
        updateSelectionInfo();
    }

    public void refreshTable() {
        trackTable.refresh();
    }

    public void selectCurrentRow() {
        selectRowByTrackIndex(viewModel.getCurrentIndex());
    }

    public int selectedTrackIndex() {
        IndexedTrack selected = trackTable.getSelectionModel().getSelectedItem();
        return selected == null ? -1 : selected.index();
    }

    private void buildPage() {
        VBox.setVgrow(playlistList, Priority.ALWAYS);
        HBox playlistControls = new HBox(6, addPlaylistButton, deletePlaylistButton);

        VBox playlistsContent = new VBox(6, playlistList, playlistControls);
        playlistsContent.getStyleClass().add("tui-panel-content");
        StackPane playlistsPanel = ViewSupport.createPanel("[1] Плейлисти", playlistsContent);
        playlistsPanel.setPrefWidth(230);

        selectionLabel.getStyleClass().add("muted-label");
        Button addFilesButton = new Button("+ Додати файли");
        addFilesButton.setOnAction(event -> chooseFiles());
        addFolderButton.setOnAction(event -> chooseFolder());
        HBox toolbar = new HBox(8, filterField, addFilesButton, addFolderButton, selectionLabel);
        HBox.setHgrow(filterField, Priority.ALWAYS);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        VBox.setVgrow(trackTable, Priority.ALWAYS);
        VBox tracksContent = new VBox(6, toolbar, trackTable, trackDetailsLabel);
        tracksContent.getStyleClass().add("tui-panel-content");
        StackPane tracksPanel = ViewSupport.createPanel("[2] Треки", tracksContent);
        HBox.setHgrow(tracksPanel, Priority.ALWAYS);

        HBox split = new HBox(10, playlistsPanel, tracksPanel);
        getStyleClass().add("page");
        VBox.setVgrow(split, Priority.ALWAYS);
        getChildren().setAll(split);
    }

    private void configureTrackTable() {
        trackTable.setPlaceholder(new Label("Немає треків"));

        TableColumn<IndexedTrack, String> numberColumn =
                textColumn("#", 40, row -> String.valueOf(row.index() + 1));
        TableColumn<IndexedTrack, String> titleColumn =
                textColumn("Назва", 220, row -> trackTitle(row.track()));
        TableColumn<IndexedTrack, String> artistColumn =
                textColumn("Виконавець", 160, row -> orDash(row.track().getArtist()));
        TableColumn<IndexedTrack, String> albumColumn =
                textColumn("Альбом", 160, row -> orDash(row.track().getAlbum()));
        TableColumn<IndexedTrack, String> durationColumn =
                textColumn("Час", 64, row -> row.track().getDurationMs() > 0
                        ? ViewSupport.formatDuration(row.track().getDurationMs()) : "--:--");
        TableColumn<IndexedTrack, String> stateColumn = createTrackStateColumn();

        titleColumn.prefWidthProperty().bind(trackTable.widthProperty().subtract(520));
        trackTable.getColumns().setAll(List.of(
                numberColumn, titleColumn, artistColumn, albumColumn, durationColumn, stateColumn));

        trackTable.setRowFactory(view -> {
            TableRow<IndexedTrack> row = new TableRow<>() {
                @Override
                protected void updateItem(IndexedTrack item, boolean empty) {
                    super.updateItem(item, empty);
                    boolean current = !empty && item != null
                            && isViewingActivePlaylist()
                            && item.index() == viewModel.getCurrentIndex();
                    if (current && !getStyleClass().contains("current-row")) {
                        getStyleClass().add("current-row");
                    } else if (!current) {
                        getStyleClass().remove("current-row");
                    }
                }
            };
            row.setOnMouseClicked(event -> {
                if (event.getClickCount() == 2 && !row.isEmpty() && row.getItem() != null) {
                    context.playerControlBar().playTrack(row.getItem().index());
                }
            });
            return row;
        });

        trackTable.setOnKeyPressed(event -> {
            if (event.getCode() != KeyCode.ENTER) {
                return;
            }
            IndexedTrack selected = trackTable.getSelectionModel().getSelectedItem();
            if (selected != null) {
                context.playerControlBar().playTrack(selected.index());
            }
            event.consume();
        });

        trackTable.setContextMenu(createTrackContextMenu());
        trackTable.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (!event.isSecondaryButtonDown()) {
                return;
            }
            Node node = event.getPickResult() == null
                    ? null : event.getPickResult().getIntersectedNode();
            TableRow<?> row = findTableRow(node);
            if (row != null && !row.isEmpty()
                    && trackTable.getSelectionModel().isSelected(row.getIndex())) {
                event.consume();
            }
        });
        trackTable.setOnContextMenuRequested(event -> {
            contextTrackIndex = -1;
            Node node = event.getPickResult() == null
                    ? null : event.getPickResult().getIntersectedNode();
            TableRow<?> row = findTableRow(node);
            if (row == null || row.isEmpty()) {
                return;
            }
            if (row.getItem() instanceof IndexedTrack indexed) {
                contextTrackIndex = indexed.index();
            }
            if (!trackTable.getSelectionModel().isSelected(row.getIndex())) {
                trackTable.getSelectionModel().clearSelection();
                trackTable.getSelectionModel().select(row.getIndex());
            }
        });
    }

    private TableColumn<IndexedTrack, String> createTrackStateColumn() {
        TableColumn<IndexedTrack, String> column = new TableColumn<>("Стан");
        column.setPrefWidth(90);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue() == null ? "" : trackState(data.getValue().track())));
        column.setCellFactory(view -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("state-srv", "state-cache", "state-loc");
                if (empty || value == null) {
                    setText(null);
                    return;
                }
                setText(value);
                if ("Кеш".equals(value)) {
                    getStyleClass().add("state-cache");
                } else if ("Сервер".equals(value)) {
                    getStyleClass().add("state-srv");
                } else {
                    getStyleClass().add("state-loc");
                }
            }
        });
        return column;
    }

    private static TableColumn<IndexedTrack, String> textColumn(
            String title, double prefWidth, Function<IndexedTrack, String> extractor) {
        TableColumn<IndexedTrack, String> column = new TableColumn<>(title);
        column.setPrefWidth(prefWidth);
        column.setSortable(false);
        column.setReorderable(false);
        column.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue() == null ? "" : extractor.apply(data.getValue())));
        column.setCellFactory(view -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? "" : value);
            }
        });
        return column;
    }

    private static TableRow<?> findTableRow(Node node) {
        Node current = node;
        while (current != null) {
            if (current instanceof TableRow<?> row) {
                return row;
            }
            current = current.getParent();
        }
        return null;
    }

    private ContextMenu createTrackContextMenu() {
        MenuItem playItem = new MenuItem("Відтворити");
        playItem.setOnAction(event -> playContextTrack());

        Menu addMenu = new Menu("Додати в плейлист");
        Menu moveMenu = new Menu("Перенести в плейлист");

        MenuItem uploadItem = new MenuItem("Завантажити на сервер");
        uploadItem.setOnAction(event -> uploadSelectedTracks());

        MenuItem deleteFromServerItem = new MenuItem("Видалити з сервера");
        deleteFromServerItem.getStyleClass().add("danger-menu-item");
        deleteFromServerItem.setOnAction(event -> deleteSelectedTracksFromServer());

        MenuItem removeItem = new MenuItem("Видалити");
        removeItem.getStyleClass().add("danger-menu-item");
        removeItem.setOnAction(event -> removeSelectedTracks());

        ContextMenu menu = new ContextMenu(playItem, addMenu, moveMenu,
                new SeparatorMenuItem(), uploadItem, deleteFromServerItem,
                new SeparatorMenuItem(), removeItem);
        menu.setOnShowing(event -> {
            List<Track> selected = selectedTracks();
            List<Track> notOnServer = tracksNotOnServer(selected);
            List<Track> onServer = tracksOnServer(selected);
            boolean hasSelection = !selected.isEmpty();

            playItem.setDisable(!hasSelection);
            addMenu.setDisable(!hasSelection);
            moveMenu.setDisable(!hasSelection);
            removeItem.setDisable(!hasSelection);
            removeItem.setText(selected.size() > 1
                    ? "Видалити (" + selected.size() + ")" : "Видалити");
            if (hasSelection) {
                fillPlaylistMenu(addMenu, false);
                fillPlaylistMenu(moveMenu, true);
            }

            uploadItem.setVisible(!notOnServer.isEmpty());
            uploadItem.setText(notOnServer.size() > 1
                    ? "Завантажити на сервер (" + notOnServer.size() + ")"
                    : "Завантажити на сервер");
            deleteFromServerItem.setVisible(!onServer.isEmpty());
            deleteFromServerItem.setText(onServer.size() > 1
                    ? "Видалити з сервера (" + onServer.size() + ")"
                    : "Видалити з сервера");
        });
        return menu;
    }

    private void fillPlaylistMenu(Menu menu, boolean move) {
        menu.getItems().clear();
        long currentId = viewModel.getViewedPlaylistId();
        for (Playlist playlist : playlistList.getItems()) {
            MenuItem item = new MenuItem(playlistDisplayName(playlist));
            boolean unavailable = playlist.getId() == currentId
                    || (!move && viewModel.isDefaultPlaylist(playlist.getId()));
            item.setDisable(unavailable);
            item.setOnAction(event -> {
                if (move) {
                    moveSelectedTracksToPlaylist(playlist);
                } else {
                    addSelectedTracksToPlaylist(playlist);
                }
            });
            menu.getItems().add(item);
        }
    }

    private void playContextTrack() {
        if (contextTrackIndex >= 0 && contextTrackIndex < viewModel.getViewedTracks().size()) {
            context.playerControlBar().playTrack(contextTrackIndex);
        } else {
            context.playerControlBar().playFromLibrary();
        }
    }

    private void updatePlaylistControls() {
        Playlist selected = playlistList.getSelectionModel().getSelectedItem();
        deletePlaylistButton.setDisable(selected == null
                || viewModel.isDefaultPlaylist(selected.getId()));
    }

    private boolean isViewingActivePlaylist() {
        return viewModel.getViewedPlaylistId() == viewModel.getActivePlaylistId();
    }

    private String playlistDisplayName(Playlist playlist) {
        return viewModel.isDefaultPlaylist(playlist.getId()) ? "Усі треки" : playlist.getName();
    }

    private void switchPlaylist(Playlist selected) {
        if (updatingPlaylistSelection || selected == null) {
            return;
        }

        try {
            viewModel.previewPlaylist(selected.getId());
            refreshRows(true);
            context.setStatus(playlistDisplayName(selected) + " · "
                    + viewModel.getViewedTracks().size() + " треків");
            context.playerControlBar().updateSeekControls();
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void createPlaylist() {
        TextInputDialog dialog = new TextInputDialog("Новий плейлист");
        dialog.setTitle("Новий плейлист");
        dialog.setHeaderText(null);
        dialog.setContentText("Назва:");
        dialog.initOwner(getScene().getWindow());
        dialog.getDialogPane().getStylesheets().add(context.stylesheetUrl());

        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty() || result.get().isBlank()) {
            return;
        }

        try {
            Playlist playlist = viewModel.createPlaylist(result.get().trim());
            refreshPlaylists();
            context.setStatus("Створено: " + playlist.getName());
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void deletePlaylist() {
        Playlist selected = playlistList.getSelectionModel().getSelectedItem();
        if (selected == null) {
            context.setStatus("Оберіть плейлист для видалення");
            return;
        }
        if (viewModel.isDefaultPlaylist(selected.getId())) {
            context.setStatus("Пункт «Усі треки» видалити не можна");
            return;
        }

        try {
            viewModel.deletePlaylist(selected.getId());
            viewModel.previewPlaylist(viewModel.getDefaultPlaylistId());
            refreshPlaylists();
            refreshRows(true);
            updatePlaylistControls();
            context.playerControlBar().updateSeekControls();
            context.setStatus("Видалено: " + selected.getName());
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private static boolean trackMatches(Track track, String query) {
        return containsIgnoreCase(track.getTitle(), query)
                || containsIgnoreCase(track.getArtist(), query)
                || containsIgnoreCase(track.getAlbum(), query)
                || containsIgnoreCase(track.getFileName(), query)
                || containsIgnoreCase(track.getLocation(), query);
    }

    private static boolean containsIgnoreCase(String value, String query) {
        return value != null && value.toLowerCase().contains(query);
    }

    private void selectRowByTrackIndex(int trackIndex) {
        if (trackIndex < 0) {
            return;
        }
        List<IndexedTrack> rows = trackTable.getItems();
        for (int row = 0; row < rows.size(); row++) {
            if (rows.get(row).index() == trackIndex) {
                trackTable.getSelectionModel().clearSelection();
                trackTable.getSelectionModel().select(row);
                return;
            }
        }
    }

    private List<Track> selectedTracks() {
        List<Track> tracks = new ArrayList<>();
        for (IndexedTrack row : trackTable.getSelectionModel().getSelectedItems()) {
            if (row != null) {
                tracks.add(row.track());
            }
        }
        return tracks;
    }

    private static List<Track> tracksNotOnServer(List<Track> tracks) {
        List<Track> result = new ArrayList<>();
        for (Track track : tracks) {
            if (track.getServerId() <= 0) {
                result.add(track);
            }
        }
        return result;
    }

    private static List<Track> tracksOnServer(List<Track> tracks) {
        List<Track> result = new ArrayList<>();
        for (Track track : tracks) {
            if (track.getServerId() > 0) {
                result.add(track);
            }
        }
        return result;
    }

    private void updateSelectionInfo() {
        List<Track> selected = selectedTracks();
        selectionLabel.setText(selected.isEmpty() ? "" : "Вибрано: " + selected.size());
        if (selected.size() == 1) {
            ViewSupport.setDetailsText(trackDetailsLabel, trackDetails(selected.get(0)));
        } else {
            ViewSupport.hideDetails(trackDetailsLabel);
        }
    }

    private void addSelectedTracksToPlaylist(Playlist target) {
        if (target == null) {
            context.setStatus("Оберіть плейлист");
            return;
        }
        if (viewModel.isDefaultPlaylist(target.getId())) {
            context.setStatus("Усі треки вже в базовому плейлисті");
            return;
        }

        List<Track> selected = selectedTracks();
        if (selected.isEmpty()) {
            context.setStatus("Виділіть трек");
            return;
        }

        try {
            viewModel.addTracksToPlaylist(target.getId(), selected);
            context.setStatus("Додано: " + selected.size());
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void moveSelectedTracksToPlaylist(Playlist target) {
        if (target == null) {
            context.setStatus("Оберіть плейлист");
            return;
        }

        List<Track> selected = selectedTracks();
        if (selected.isEmpty()) {
            context.setStatus("Виділіть трек");
            return;
        }

        long sourceId = viewModel.getViewedPlaylistId();
        if (target.getId() == sourceId) {
            context.setStatus("Оберіть інший плейлист");
            return;
        }

        try {
            boolean fromDefault = viewModel.isDefaultPlaylist(sourceId);
            boolean currentMoved = !fromDefault && selected.contains(viewModel.getCurrentTrack());
            viewModel.moveTracksToPlaylist(target.getId(), selected);
            if (!fromDefault) {
                refreshRows(false);
                if (currentMoved) {
                    context.playerControlBar().resetNowPlaying();
                }
            }
            context.playerControlBar().updateSeekControls();
            context.setStatus((fromDefault ? "Додано: " : "Перенесено: ") + selected.size());
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void removeSelectedTracks() {
        List<Integer> indices = new ArrayList<>();
        for (IndexedTrack row : trackTable.getSelectionModel().getSelectedItems()) {
            if (row != null) {
                indices.add(row.index());
            }
        }
        if (indices.isEmpty()) {
            context.setStatus("Виділіть треки для видалення");
            return;
        }

        indices.sort(Comparator.reverseOrder());
        int removedCount = 0;
        try {
            viewModel.activateViewedPlaylist();
            boolean currentRemoved = indices.contains(viewModel.getCurrentIndex());
            for (int index : indices) {
                if (viewModel.removeTrackAt(index) != null) {
                    removedCount++;
                }
            }
            refreshRows(false);
            if (currentRemoved) {
                context.playerControlBar().resetNowPlaying();
            }
            context.playerControlBar().updateSeekControls();
            context.setStatus("Видалено: " + removedCount);
        } catch (RuntimeException e) {
            context.setStatus("Помилка: " + e.getMessage());
        }
    }

    private void chooseFiles() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Обрати аудіофайли");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                "Аудіофайли", "*.mp3", "*.wav", "*.flac", "*.ogg", "*.aiff", "*.aif", "*.au"));

        List<File> files = chooser.showOpenMultipleDialog(getScene().getWindow());
        if (files == null || files.isEmpty()) {
            return;
        }

        context.setStatus("Читання метаданих: " + files.size() + " файлів...");
        CompletableFuture.supplyAsync(() -> files.stream()
                        .map(AudioMetadataReader::read)
                        .toList())
                .whenComplete((tracks, error) -> Platform.runLater(
                        () -> finishImport(tracks, error, "Додано файлів")));
    }

    private void chooseFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Обрати папку з аудіофайлами");
        File directory = chooser.showDialog(getScene().getWindow());
        if (directory == null) {
            return;
        }

        context.setStatus("Сканування папки: " + directory.getName() + "...");
        CompletableFuture.supplyAsync(() -> scanFolder(directory.toPath()))
                .whenComplete((tracks, error) -> Platform.runLater(
                        () -> finishImport(tracks, error, "Додано з папки")));
    }

    private static List<Track> scanFolder(Path root) {
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile)
                    .filter(LibraryPane::isSupportedAudio)
                    .sorted()
                    .map(path -> AudioMetadataReader.read(path.toFile()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Не вдалося просканувати папку " + root, e);
        }
    }

    private static boolean isSupportedAudio(Path path) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return false;
        }
        return SUPPORTED_AUDIO_EXTENSIONS.contains(
                name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private void finishImport(List<Track> tracks, Throwable error, String action) {
        if (error != null) {
            context.setStatus("Не вдалося додати файли: " + ViewSupport.errorMessage(error));
            return;
        }
        if (tracks == null || tracks.isEmpty()) {
            context.setStatus("Аудіофайлів не знайдено");
            return;
        }

        try {
            viewModel.addTracksAndSave(tracks);
        } catch (RuntimeException e) {
            context.setStatus("Не вдалося зберегти треки: " + e.getMessage());
            return;
        }

        refreshRows(true);
        context.setStatus(action + ": " + tracks.size() + " — синхронізація з сервером...");
        context.runBackgroundSync(false);
    }

    private void uploadSelectedTracks() {
        List<Track> targets = tracksNotOnServer(selectedTracks());
        if (targets.isEmpty()) {
            context.setStatus("Виділені треки вже на сервері");
            return;
        }

        context.setStatus("Завантаження на сервер: " + targets.size() + "...");
        CompletableFuture.supplyAsync(() -> runBulk(targets, viewModel::uploadTrackFile))
                .whenComplete((outcome, error) -> Platform.runLater(() -> {
                    if (error != null) {
                        context.setStatus("Сервер: " + ViewSupport.errorMessage(error));
                        return;
                    }
                    trackTable.refresh();
                    context.setStatus(bulkSummary("Надіслано на сервер", targets.size(), outcome));
                }));
    }

    private void deleteSelectedTracksFromServer() {
        List<Track> targets = tracksOnServer(selectedTracks());
        if (targets.isEmpty()) {
            context.setStatus("Виділені треки відсутні на сервері");
            return;
        }

        context.setStatus("Видалення з сервера: " + targets.size() + "...");
        CompletableFuture.supplyAsync(() -> runBulk(targets, viewModel::deleteTrackFromServer))
                .whenComplete((outcome, error) -> Platform.runLater(() -> {
                    if (error != null) {
                        context.setStatus("Сервер: " + ViewSupport.errorMessage(error));
                        return;
                    }
                    refreshRows(false);
                    if (!viewModel.isPlaying()) {
                        context.playerControlBar().updateNowPlayingFromQueue();
                    }
                    context.playerControlBar().updateSeekControls();
                    context.setStatus(bulkSummary("Видалено з сервера", targets.size(), outcome));
                }));
    }

    private static BulkOutcome runBulk(List<Track> tracks, Consumer<Track> action) {
        int succeeded = 0;
        String firstError = null;
        for (Track track : tracks) {
            try {
                action.accept(track);
                succeeded++;
            } catch (RuntimeException e) {
                if (firstError == null) {
                    firstError = track + ": " + ViewSupport.errorMessage(e);
                }
            }
        }
        return new BulkOutcome(succeeded, firstError);
    }

    private static String bulkSummary(String action, int total, BulkOutcome outcome) {
        StringBuilder summary = new StringBuilder(action).append(": ").append(outcome.succeeded());
        int failed = total - outcome.succeeded();
        if (failed > 0) {
            summary.append(" · з помилкою: ").append(failed);
            if (outcome.firstError() != null) {
                summary.append(" (").append(outcome.firstError()).append(")");
            }
        }
        return summary.toString();
    }

    private String trackDetails(Track track) {
        String full = track.formatWith(mediaInfoFormatter);
        String name = track.toString();
        String details;

        if (full.startsWith(name)) {
            details = full.substring(name.length()).trim();
        } else {
            int separator = full.indexOf(" | ");
            details = separator >= 0 ? full.substring(separator + 3).trim() : full;
        }

        if (details.startsWith("|")) {
            details = details.substring(1).trim();
        }
        return details;
    }

    private static String trackTitle(Track track) {
        String title = track.getTitle();
        if (ViewSupport.hasText(title)) {
            return Track.hasTimestampPrefix(title) ? Track.normalizeFileName(title) : title.trim();
        }
        String name = ViewSupport.hasText(track.getFileName())
                ? track.getFileName() : track.getLocation();
        String normalized = Track.normalizeFileName(name);
        return normalized.isEmpty() ? "Без назви" : normalized;
    }

    private static String orDash(String value) {
        return ViewSupport.hasText(value) ? value.trim() : "-";
    }

    private static String trackState(Track track) {
        if (track.getServerId() <= 0) {
            return "Локально";
        }
        return TrackSyncClient.isCacheFile(track.getLocation()) ? "Кеш" : "Сервер";
    }

    private record BulkOutcome(int succeeded, String firstError) {
    }

    private record IndexedTrack(int index, Track track) {
    }
}
