package ua.kpi.musicplayer.view.component;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;

public final class ViewSupport {

    private ViewSupport() {
    }

    public static StackPane createPanel(String title, Node content) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("tui-panel-title");
        titleLabel.setTranslateY(-9);

        StackPane panel = new StackPane(content);
        panel.getStyleClass().add("tui-panel");
        StackPane.setAlignment(titleLabel, Pos.TOP_LEFT);
        StackPane.setMargin(titleLabel, new Insets(0, 0, 0, 8));
        panel.getChildren().add(titleLabel);
        return panel;
    }

    public static void configureDetailsLabel(Label label) {
        label.getStyleClass().add("media-details");
        label.setWrapText(true);
        hideDetails(label);
    }

    public static void setDetailsText(Label label, String text) {
        boolean visible = hasText(text);
        label.setText(visible ? text : "");
        label.setVisible(visible);
        label.setManaged(visible);
    }

    public static void hideDetails(Label label) {
        setDetailsText(label, null);
    }

    public static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public static String errorMessage(Throwable error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        return hasText(cause.getMessage()) ? cause.getMessage() : cause.toString();
    }

    public static String formatDuration(long durationMs) {
        long totalSeconds = durationMs / 1000;
        return String.format("%02d:%02d", totalSeconds / 60, totalSeconds % 60);
    }

    public static String stylesheetUrl() {
        return stylesheetUrl("styles.css");
    }

    public static String stylesheetUrl(String resourceName) {
        return ViewSupport.class.getResource(
                "/ua/kpi/musicplayer/view/" + resourceName).toExternalForm();
    }
}
