package org.eugene.ui;

import com.amazonaws.auth.BasicAWSCredentials;
import javafx.beans.binding.Bindings;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.eugene.core.common.AWSS3Reader;

import java.util.Optional;

final class SetAWSDialog {
    static Optional<AWSS3Reader.Request> show(Stage stage) {
        var dialog = new ViewerDialog<AWSS3Reader.Request>(stage, "Open from S3");
        var pane = dialog.getDialogPane();
        pane.setPrefWidth(450);
        var endpoint = new TextField();
        endpoint.setPromptText("Leave blank for AWS or enter https://s3.example.com");
        var pathStyle = new CheckBox("Use path-style access");
        pathStyle.setTooltip(new Tooltip("Send the bucket in the URL path, e.g. https://host/bucket/key"));
        var region = new TextField();
        region.setPromptText("Signing region, e.g. us-east-1");
        var bucket = new TextField();
        bucket.setPromptText("my-bucket");
        var key = new TextField();
        key.setPromptText("data/orders.parquet");
        var access = new TextField();
        var secret = new PasswordField();
        var invalid = Bindings.createBooleanBinding(
                () -> !AWSS3Reader.validEndpoint(endpoint.getText()), endpoint.textProperty());
        var hint = new Label("Use http:// or https:// and omit the bucket and path.");
        hint.setWrapText(true);
        hint.visibleProperty().bind(invalid);
        pane.setContent(new VBox(6, new Label("Endpoint (optional)"), endpoint, hint, pathStyle,
                new Label("Region"), region, new Label("Bucket"), bucket,
                new Label("Object key"), key, new Label("Access key"), access,
                new Label("Secret key"), secret));
        var open = new ButtonType("Open", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(open, ButtonType.CANCEL);
        pane.lookupButton(open).disableProperty().bind(invalid.or(Bindings.createBooleanBinding(
                () -> region.getText().isBlank() || bucket.getText().isBlank() || key.getText().isBlank()
                        || access.getText().isBlank() || secret.getText().isBlank(),
                region.textProperty(), bucket.textProperty(), key.textProperty(),
                access.textProperty(), secret.textProperty())));
        dialog.setResultConverter(button -> button == open
                ? new AWSS3Reader.Request(bucket.getText().strip(), key.getText(), region.getText().strip(),
                    endpoint.getText().strip(), pathStyle.isSelected(),
                    new BasicAWSCredentials(access.getText().strip(), secret.getText()))
                : null);
        return dialog.showAndWait();
    }
}
