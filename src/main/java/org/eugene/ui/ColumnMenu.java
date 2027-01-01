package org.eugene.ui;

import javafx.beans.binding.Bindings;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Consumer;

import static org.eugene.ui.ColumnFormat.*;

final class ColumnMenu extends ContextMenu {
    private final ColumnFormat format;
    private final TableColumn<?, ?> column;
    private final Runnable refresh;

    ColumnMenu(TableColumn<?, ?> column, ColumnFormat format, Runnable refresh) {
        this.column = column;
        this.format = format;
        this.refresh = refresh;
        getItems().add(new MenuItem("Column Format"));
        setOnShowing(e -> build());
    }

    private void build() {
        var items = getItems();
        items.clear();
        if (format.numeric()) {
            var display = new Menu("Display As");
            for (Mode mode : Mode.values()) {
                if (mode.precision >= 0) break;
                display.getItems().add(choice(mode.label, format.mode == mode, () -> select(mode)));
            }
            if (format.kind == Kind.INTEGER) {
                var unix = new Menu("Unix Timestamp");
                for (Mode mode : Mode.values()) {
                    if (mode.precision >= 0) unix.getItems().add(choice(mode.label, format.mode == mode, () -> select(mode)));
                }
                display.getItems().add(unix);
            }
            items.add(display);
            if (!format.epoch()) {
                var digits = new Menu("Decimal Places");
                for (int i : List.of(-1, 0, 1, 2, 3)) {
                    digits.getItems().add(choice(i < 0 ? "Auto" : Integer.toString(i),
                            format.digits == i, () -> setDigits(i)));
                }
                digits.getItems().add(choice("Custom…", format.digits > 3, this::chooseDigits));
                items.add(digits);
                if (format.mode != Mode.SCIENTIFIC) items.add(toggle("Thousands Separator", format.grouping, on -> {
                    if (format.mode == Mode.ORIGINAL) select(Mode.DECIMAL);
                    format.grouping = on;
                }));
            }
        }
        if (format.epoch() || format.kind == Kind.INSTANT || format.kind == Kind.TIMESTAMP
                || format.kind == Kind.DATE || format.kind == Kind.TIME) {
            var dates = new Menu("Date / Time Format");
            if (!format.epoch()) dates.getItems().add(date("Original", Style.ORIGINAL));
            if (format.kind == Kind.TIME) dates.getItems().add(date("HH:mm:ss", Style.STANDARD));
            else {
                dates.getItems().add(date("yyyy-MM-dd", Style.STANDARD));
                dates.getItems().add(date("MM/dd/yyyy", Style.US));
                dates.getItems().add(date("dd/MM/yyyy", Style.EUROPEAN));
                if (format.kind != Kind.DATE) dates.getItems().add(date("ISO 8601", Style.ISO));
            }
            items.add(dates);
            if (format.epoch() || format.kind == Kind.INSTANT) {
                var zones = new Menu("Time Zone");
                zones.getItems().add(zone("UTC", ZoneOffset.UTC));
                zones.getItems().add(zone("Local (" + ZoneId.systemDefault() + ")", ZoneId.systemDefault()));
                for (String id : List.of("Asia/Shanghai", "Asia/Tokyo", "Europe/London",
                        "America/New_York", "America/Los_Angeles")) zones.getItems().add(zone(id, ZoneId.of(id)));
                zones.getItems().add(choice("Other…", false, this::chooseZone));
                items.add(zones);
            }
        }
        items.add(toggle("Word Wrap", format.wrap, on -> format.wrap = on));
        if (format.kind == Kind.TEXT) items.add(toggle("Show Invisible Characters", format.whitespace,
                on -> format.whitespace = on));
        var reset = new MenuItem("Reset Column Format");
        reset.setOnAction(e -> { format.reset(); refresh.run(); });
        items.addAll(new SeparatorMenuItem(), reset);
    }

    private void setDigits(int digits) {
        if (format.mode == Mode.ORIGINAL && digits >= 0) select(Mode.DECIMAL);
        format.digits = digits;
    }

    private void chooseDigits() {
        var dialog = new ViewerDialog<Integer>(column.getTableView().getScene().getWindow(), "Decimal Places");
        var input = new TextField(Integer.toString(format.digits < 0 ? 4 : format.digits));
        input.selectAll();
        var pane = dialog.getDialogPane();
        pane.setContent(new VBox(8, new Label("Decimal places (0–38)"), input));
        pane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        pane.lookupButton(ButtonType.OK).disableProperty().bind(Bindings.createBooleanBinding(
                () -> !input.getText().matches("[0-9]{1,2}") || Integer.parseInt(input.getText()) > 38,
                input.textProperty()));
        dialog.setResultConverter(b -> b == ButtonType.OK ? Integer.parseInt(input.getText()) : null);
        dialog.showAndWait().ifPresent(this::setDigits);
    }

    private void select(Mode mode) {
        if (mode == Mode.SCALE) {
            var input = new TextField(format.scale.toPlainString());
            var dialog = new ViewerDialog<BigDecimal>(column.getTableView().getScene().getWindow(), "Custom Scale");
            var pane = dialog.getDialogPane();
            pane.setContent(new VBox(8, new Label("Multiply values by (e.g. 0.01 for cents)"), input));
            pane.getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            pane.lookupButton(ButtonType.OK).disableProperty().bind(Bindings.createBooleanBinding(
                    () -> !input.getText().matches("[+-]?[0-9]{1,18}(\\.[0-9]{1,18})?"), input.textProperty()));
            dialog.setResultConverter(b -> b == ButtonType.OK ? new BigDecimal(input.getText()) : null);
            var result = dialog.showAndWait();
            if (result.isEmpty()) return;
            format.scale = result.get();
        }
        format.mode = mode;
        format.style = format.epoch() ? Style.STANDARD : Style.ORIGINAL;
        if (format.epoch() || mode == Mode.ORIGINAL) {
            format.digits = -1;
            format.grouping = false;
        }
    }

    private void chooseZone() {
        var dialog = new ViewerDialog<String>(column.getTableView().getScene().getWindow(), "Time Zone");
        var zones = new ComboBox<String>();
        zones.getItems().setAll(ZoneId.getAvailableZoneIds().stream().sorted().toList());
        zones.setValue(format.zone.equals(ZoneOffset.UTC) ? "UTC" : format.zone.getId());
        dialog.getDialogPane().setContent(zones);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        dialog.setResultConverter(b -> b == ButtonType.OK ? zones.getValue() : null);
        dialog.showAndWait().ifPresent(id -> setZone(ZoneId.of(id)));
    }

    private void setZone(ZoneId zone) {
        format.zone = zone;
        if (format.style == Style.ORIGINAL) format.style = Style.STANDARD;
    }

    private MenuItem zone(String label, ZoneId zone) {
        return choice(label, format.zone.equals(zone), () -> setZone(zone));
    }

    private MenuItem date(String label, Style style) {
        return choice(label, format.style == style, () -> format.style = style);
    }

    private MenuItem choice(String label, boolean selected, Runnable action) {
        var item = new RadioMenuItem(label);
        item.setSelected(selected);
        item.setOnAction(e -> { action.run(); refresh.run(); });
        return item;
    }

    private MenuItem toggle(String label, boolean selected, Consumer<Boolean> action) {
        var item = new CheckMenuItem(label);
        item.setSelected(selected);
        item.setOnAction(e -> { action.accept(item.isSelected()); refresh.run(); });
        return item;
    }
}
