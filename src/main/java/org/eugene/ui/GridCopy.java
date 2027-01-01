package org.eugene.ui;

import javafx.beans.InvalidationListener;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.*;

import java.util.*;
import java.util.function.BiFunction;

final class GridCopy {
    private GridCopy() {}

    static void install(TableView<List<String>> grid,
                        BiFunction<Integer, String, List<MenuItem>> actions) {
        var selection = grid.getSelectionModel();
        selection.setSelectionMode(SelectionMode.MULTIPLE);
        var copy = new MenuItem("Copy");
        var headers = new MenuItem("Copy with Headers");
        var menu = new ContextMenu(copy, headers);
        grid.getItems().addListener((InvalidationListener) items -> menu.hide());
        copy.setOnAction(event -> copy(grid, false));
        headers.setOnAction(event -> copy(grid, true));
        grid.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.isShortcutDown() && event.getCode() == KeyCode.C
                    && !event.isShiftDown() && !event.isAltDown() && !selection.isEmpty()) {
                copy(grid, false);
                event.consume();
            }
        });
        grid.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            var cell = target(event.getTarget());
            if (cell != null && cell.getTableColumn().getUserData() == null
                    && event.getButton() == MouseButton.PRIMARY) {
                selectRow(grid, cell.getIndex());
            }
        });
        grid.setOnContextMenuRequested(event -> {
            String name = null;
            int targetRow = -1;
            if (event.isKeyboardTrigger()) {
                if (selection.isEmpty()) return;
                if (selection.getSelectedCells().size() == 1) {
                    var position = selection.getSelectedCells().get(0);
                    targetRow = position.getRow();
                    if (position.getTableColumn() != null) name = (String) position.getTableColumn().getUserData();
                }
            } else {
                var cell = target(event.getTarget());
                if (cell == null) return;
                int row = cell.getIndex();
                int index = grid.getVisibleLeafColumns().indexOf(cell.getTableColumn());
                if (index < 0) return;
                var column = grid.getVisibleLeafColumn(index);
                if (column.getUserData() == null) selectRow(grid, row);
                else {
                    if (!selection.isSelected(row, column)) selection.clearAndSelect(row, column);
                    targetRow = row;
                    name = (String) column.getUserData();
                }
            }
            menu.getItems().setAll(copy, headers);
            if (name != null && targetRow >= 0 && targetRow < grid.getItems().size()) {
                var extra = actions.apply(targetRow, name);
                if (!extra.isEmpty()) {
                    menu.getItems().add(new SeparatorMenuItem());
                    menu.getItems().addAll(extra);
                }
            }
            menu.show(grid, event.getScreenX(), event.getScreenY());
            event.consume();
        });
    }

    private static TableCell<?, ?> target(Object target) {
        while (target instanceof Node node) {
            if (node instanceof TableCell<?, ?> cell) return cell.isEmpty() ? null : cell;
            target = node.getParent();
        }
        return null;
    }

    private static void selectRow(TableView<List<String>> grid, int row) {
        var columns = grid.getVisibleLeafColumns();
        if (columns.size() < 2) return;
        var selection = grid.getSelectionModel();
        selection.clearSelection();
        selection.selectRange(row, columns.get(1), row, columns.get(columns.size() - 1));
        grid.requestFocus();
    }

    private static void copy(TableView<List<String>> grid, boolean headers) {
        var columns = grid.getVisibleLeafColumns();
        var selected = new TreeMap<Integer, BitSet>();
        for (var position : grid.getSelectionModel().getSelectedCells()) {
            int index = columns.indexOf(position.getTableColumn());
            if (index <= 0) continue;
            selected.computeIfAbsent(position.getRow(), key -> new BitSet()).set(index);
        }
        if (selected.isEmpty()) return;
        var used = new BitSet();
        selected.values().forEach(used::or);
        var rows = new StringJoiner("\n");
        if (headers) rows.add(line(used, index -> (String) columns.get(index).getUserData(), true));
        boolean tabular = headers || selected.size() > 1 || used.cardinality() > 1;
        selected.forEach((row, cells) -> rows.add(line(used, index ->
                cells.get(index) ? Objects.toString(columns.get(index).getCellData(row), Constants.NULL) : "", tabular)));
        var content = new ClipboardContent();
        content.putString(rows.toString());
        Clipboard.getSystemClipboard().setContent(content);
    }

    static String line(BitSet columns, java.util.function.IntFunction<String> values, boolean tabular) {
        var result = new StringJoiner("\t");
        for (int i = columns.nextSetBit(0); i >= 0; i = columns.nextSetBit(i + 1)) {
            String value = Objects.requireNonNullElse(values.apply(i), Constants.NULL);
            if (tabular && (value.contains("\t") || value.contains("\n")
                    || value.contains("\r") || value.contains("\""))) {
                value = "\"" + value.replace("\"", "\"\"") + "\"";
            }
            result.add(value);
        }
        return result.toString();
    }
}
