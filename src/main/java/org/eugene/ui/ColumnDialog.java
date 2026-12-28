package org.eugene.ui;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.*;

final class ColumnDialog {
    private record Field(String name, String type, BooleanProperty checked) {}

    static Optional<List<String>> show(Stage stage, Map<String, String> types, List<String> selected) {
        var dialog = new ViewerDialog<List<String>>(stage, "Select Columns");
        dialog.setResizable(true);
        var pane = dialog.getDialogPane();
        var count = new SimpleIntegerProperty(selected.size());
        var initial = new HashSet<>(selected);
        var fields = FXCollections.<Field>observableArrayList();
        types.forEach((name, type) -> {
            var checked = new SimpleBooleanProperty(initial.contains(name));
            checked.addListener((obs, before, after) -> count.set(count.get() + (after ? 1 : -1)));
            fields.add(new Field(name, type.toUpperCase(Locale.ROOT), checked));
        });

        var search = new TextField();
        search.setPromptText("Search columns");
        var matches = fields.filtered(field -> true);
        var list = new ListView<>(matches);
        list.setPlaceholder(new Label("No matching columns"));
        list.setPrefSize(420, 300);
        list.setFixedCellSize(34);
        list.setCellFactory(view -> new FieldCell());

        var all = new Button("Select All");
        var none = new Button("Deselect All");
        all.setOnAction(event -> matches.forEach(field -> field.checked().set(true)));
        none.setOnAction(event -> matches.forEach(field -> field.checked().set(false)));
        search.textProperty().addListener((obs, old, text) -> {
            String query = text.strip().toLowerCase(Locale.ROOT);
            matches.setPredicate(field -> field.name().toLowerCase(Locale.ROOT).contains(query));
            all.setText(query.isEmpty() ? "Select All" : "Select Matches");
            none.setText(query.isEmpty() ? "Deselect All" : "Deselect Matches");
            all.setDisable(matches.isEmpty());
            none.setDisable(matches.isEmpty());
        });
        var summary = new Label();
        summary.textProperty().bind(count.asString("%d of " + fields.size() + " selected"));
        var space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        var actions = new HBox(8, all, none, space, summary);
        actions.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(list, Priority.ALWAYS);
        pane.setContent(new VBox(12, search, actions, list));
        var apply = new ButtonType("Apply", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(apply, ButtonType.CANCEL);
        pane.lookupButton(apply).disableProperty().bind(count.isEqualTo(0));
        dialog.setResultConverter(button -> button != apply ? null : fields.stream()
                .filter(field -> field.checked().get()).map(Field::name).toList());
        return dialog.showAndWait();
    }

    // ListView reuses cells during selection and filtering. Keep the graphic owned
    // by the cell and only change the field it is bound to.
    private static final class FieldCell extends ListCell<Field> {
        private final CheckBox check = new CheckBox();
        private final Label type = new Label();
        private final HBox line = new HBox(12, check, type);

        FieldCell() {
            check.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(check, Priority.ALWAYS);
            type.getStyleClass().add("format-hint");
            type.setMinWidth(Region.USE_PREF_SIZE);
            line.setAlignment(Pos.CENTER_LEFT);
        }

        @Override
        protected void updateItem(Field field, boolean empty) {
            Field previous = getItem();
            if (previous != null) check.selectedProperty().unbindBidirectional(previous.checked());
            super.updateItem(field, empty);
            if (empty || field == null) {
                setGraphic(null);
                return;
            }
            check.setText(field.name());
            type.setText(field.type());
            check.selectedProperty().bindBidirectional(field.checked());
            setGraphic(line);
        }
    }
}
