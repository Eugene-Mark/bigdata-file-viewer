package org.eugene.ui;

import javafx.scene.control.ButtonType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.net.URI;
import java.util.Properties;

final class AboutDialog {
    static void show(Stage stage) {
        var dialog = new ViewerDialog<Void>(stage, "About Bigdata File Viewer");
        var author = new Hyperlink("Eugene-Mark on GitHub");
        author.setOnAction(event -> browse("https://github.com/Eugene-Mark"));
        dialog.getDialogPane().setContent(new VBox(10, new Label("Bigdata File Viewer · " + version()),
                new Label("Open and explore Parquet, ORC and Avro files."), author));
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.showAndWait();
    }

    private static String version() {
        var properties = new Properties();
        try (var in = Main.class.getResourceAsStream("/META-INF/maven/org.eugene/BigdataFileViewer/pom.properties")) {
            if (in != null) properties.load(in);
        } catch (java.io.IOException ignored) {
            // Running from an IDE may omit Maven metadata.
        }
        return properties.getProperty("version", "Development build");
    }

    static void browse(String url) {
        try {
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception ex) {
            Notifier.error("Could not launch the browser. Open " + url);
        }
    }
}
