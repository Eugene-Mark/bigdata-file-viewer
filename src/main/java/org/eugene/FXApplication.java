package org.eugene;

import javafx.application.Application;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.eugene.config.Config;
import org.eugene.controller.Renderer;
import org.eugene.persistent.PhysicalDB;

public class FXApplication extends Application {
    @Override
    public void start(Stage stage) {
        if (Config.getInstance().enableAnalytics()) {
            PhysicalDB.getInstance().init();
        }
        var bounds = Screen.getPrimary().getVisualBounds();
        VBox root = new VBox();
        Scene scene = new Scene(root, bounds.getWidth() / 1.2, bounds.getHeight() / 1.2);
        // JavaFX 17 keeps focus after a mouse click. Show focus cues for keyboard input only.
        PseudoClass keyboard = PseudoClass.getPseudoClass("keyboard");
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> root.pseudoClassStateChanged(keyboard, false));
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> root.pseudoClassStateChanged(keyboard, true));
        scene.getStylesheets().add(getClass().getResource("/viewer.css").toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(640);
        stage.setMinHeight(460);
        stage.getIcons().add(new Image(getClass().getResourceAsStream("/icons8-owl-64.png")));
        stage.setTitle("Bigdata File Viewer");
        Renderer renderer = new Renderer(stage);
        renderer.initUI();
        stage.show();
        var args = getParameters().getUnnamed();
        if (args.size() == 1 && !args.get(0).startsWith("-")) {
            var file = new java.io.File(args.get(0));
            if (file.isFile()) javafx.application.Platform.runLater(() -> renderer.openLocalFile(file));
        }
    }
}
