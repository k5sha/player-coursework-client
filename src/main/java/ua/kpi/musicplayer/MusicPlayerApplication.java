package ua.kpi.musicplayer;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import ua.kpi.musicplayer.view.MainView;
import ua.kpi.musicplayer.viewmodel.MusicPlayerViewModel;

public class MusicPlayerApplication extends Application {

    private MusicPlayerViewModel viewModel;
    private MainView view;

    @Override
    public void start(Stage stage) {
        viewModel = new MusicPlayerViewModel();
        view = new MainView(viewModel);

        stage.setTitle("Music Player");

        Scene scene = new Scene(view, 1020, 700);
        scene.setFill(Color.web("#0d1117"));
        scene.getStylesheets().add(
                getClass().getResource("/ua/kpi/musicplayer/view/styles.css").toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(900);
        stage.setMinHeight(560);
        stage.show();
    }

    @Override
    public void stop() {
        if (view != null) {
            view.saveSnapshot();
        }
        if (viewModel != null) {
            viewModel.stop();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
