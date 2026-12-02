package ua.kpi.musicplayer.view.component;

import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import ua.kpi.musicplayer.audio.equalizer.Equalizer;
import ua.kpi.musicplayer.view.MainViewContext;
import ua.kpi.musicplayer.viewmodel.MusicPlayerViewModel;

public class EqualizerPane extends VBox {

    private final MainViewContext context;
    private final MusicPlayerViewModel viewModel;

    private final ComboBox<Equalizer.Preset> presetBox = new ComboBox<>();
    private final Slider lowEqSlider;
    private final Slider midEqSlider;
    private final Slider highEqSlider;
    private boolean updatingControls;

    public EqualizerPane(MainViewContext context, MusicPlayerViewModel viewModel) {
        this.context = context;
        this.viewModel = viewModel;

        lowEqSlider = createEqSlider(Equalizer.LOW_BAND);
        midEqSlider = createEqSlider(Equalizer.MID_BAND);
        highEqSlider = createEqSlider(Equalizer.HIGH_BAND);

        presetBox.getItems().setAll(Equalizer.Preset.values());
        presetBox.setValue(Equalizer.Preset.FLAT);
        presetBox.setPromptText("Власний");
        presetBox.setOnAction(event -> {
            Equalizer.Preset preset = presetBox.getValue();
            if (preset == null) {
                return;
            }
            viewModel.applyEqualizerPreset(preset);
            updateControls();
            context.setStatus("Еквалайзер: " + preset.getDisplayName());
        });

        buildPage();
    }

    public void updateControls() {
        updatingControls = true;
        try {
            lowEqSlider.setValue(viewModel.getBandGainDb(Equalizer.LOW_BAND));
            midEqSlider.setValue(viewModel.getBandGainDb(Equalizer.MID_BAND));
            highEqSlider.setValue(viewModel.getBandGainDb(Equalizer.HIGH_BAND));
        } finally {
            updatingControls = false;
        }
    }

    private void buildPage() {
        Label presetTitle = new Label("Пресет");
        presetTitle.getStyleClass().add("muted-label");
        Button resetButton = new Button("[Скинути]");
        resetButton.setOnAction(event -> {
            viewModel.resetEqualizer();
            presetBox.setValue(Equalizer.Preset.FLAT);
            updateControls();
            context.setStatus("Еквалайзер скинуто");
        });
        presetBox.setPrefWidth(200);
        HBox presetRow = new HBox(8, presetTitle, presetBox, resetButton);
        presetRow.setAlignment(Pos.CENTER_LEFT);

        HBox bands = new HBox(48,
                createBandColumn("Низькі", lowEqSlider),
                createBandColumn("Середні", midEqSlider),
                createBandColumn("Високі", highEqSlider));
        bands.getStyleClass().add("eq-bands");
        bands.setAlignment(Pos.CENTER);

        VBox content = new VBox(18, presetRow, bands);
        content.getStyleClass().add("tui-panel-content");
        StackPane panel = ViewSupport.createPanel("[Еквалайзер]", content);

        getStyleClass().add("page");
        getChildren().setAll(panel);
        VBox.setVgrow(panel, Priority.ALWAYS);
    }

    private VBox createBandColumn(String title, Slider slider) {
        Label valueLabel = new Label(formatGain((float) slider.getValue()));
        valueLabel.getStyleClass().add("muted-label");
        slider.valueProperty().addListener((observable, oldValue, newValue) ->
                valueLabel.setText(formatGain(newValue.floatValue())));

        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("muted-label");
        VBox column = new VBox(6, titleLabel, slider, valueLabel);
        column.setAlignment(Pos.CENTER);
        return column;
    }

    private Slider createEqSlider(int band) {
        Slider slider = new Slider(Equalizer.MIN_GAIN_DB, Equalizer.MAX_GAIN_DB,
                viewModel.getBandGainDb(band));
        slider.setOrientation(Orientation.VERTICAL);
        slider.setPrefHeight(170);
        slider.setBlockIncrement(1);
        slider.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (updatingControls) {
                return;
            }
            boolean clamped = viewModel.setBandGainDb(band, newValue.floatValue());
            presetBox.setValue(null);
            if (clamped) {
                context.setStatus("Еквалайзер: значення обмежено до "
                        + formatGain(viewModel.getBandGainDb(band)) + " (діапазон -12…+12 дБ)");
            }
        });
        return slider;
    }

    private static String formatGain(float gainDb) {
        return String.format("%+.1f дБ", gainDb);
    }
}
