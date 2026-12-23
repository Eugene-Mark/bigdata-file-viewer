package org.eugene;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.eugene.controller.Renderer;
import org.eugene.persistent.PhysicalDB;
import org.eugene.ui.CustomizedMenuBar;

public class FXApplication extends Application {
    @Override
    public void start(Stage stage) {
        PhysicalDB.getInstance().init();
        var bounds = Screen.getPrimary().getVisualBounds();
        VBox root = new VBox();
        Scene scene = new Scene(root, bounds.getWidth() / 1.2, bounds.getHeight() / 1.2);
        scene.getStylesheets().add(getClass().getResource("/viewer.css").toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(640);
        stage.setMinHeight(460);
        stage.getIcons().add(new Image(getClass().getResourceAsStream("/icons8-owl-64.png")));
        stage.setTitle("Bigdata File Viewer");
        Renderer renderer = new Renderer(stage);
        root.getChildren().add(new CustomizedMenuBar(stage, renderer));
        renderer.initUI();
        stage.show();
    }
}
