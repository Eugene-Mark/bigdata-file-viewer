package org.eugene.ui;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.eugene.controller.Renderer;
import org.eugene.persistent.VirtualDB;

import java.util.List;
import java.util.Locale;

public class Table {
    private final TableView<List<String>> grid = new TableView<>();
    private final Label range = new Label();
    private final Label current = new Label();
    private final Button first = new Button(null, ViewerIcon.FIRST.create());
    private final Button previous = new Button(null, ViewerIcon.LEFT.create());
    private final Button next = new Button(null, ViewerIcon.RIGHT.create());
    private final Button last = new Button(null, ViewerIcon.LAST.create());
    private List<List<String>> rows;
    private int page;
    private int pageSize;
    private int start;

    public Table(Stage stage, Renderer renderer) {
        grid.setMinSize(0, 0);
        grid.getSelectionModel().setCellSelectionEnabled(true);
        grid.getSelectionModel().getSelectedCells().addListener((javafx.beans.InvalidationListener) change -> {
            var cells = grid.getSelectionModel().getSelectedCells();
            if (cells.isEmpty()) return;
            var column = cells.get(0).getTableColumn();
            if (column == null || column.getUserData() == null) return;
            String name = (String) column.getUserData();
            renderer.refreshAggregationPane(name);
            renderer.refreshProportionPane(name);
        });
    }

    public void setVBox(VBox box) {
        VBox.setVgrow(grid, Priority.ALWAYS);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox pager = new HBox(6, range, spacer, first, previous, current, next, last);
        pager.getStyleClass().add("pager");
        first.setAccessibleText("First page");
        previous.setAccessibleText("Previous page");
        next.setAccessibleText("Next page");
        last.setAccessibleText("Last page");
        first.setOnAction(event -> showPage(0));
        previous.setOnAction(event -> showPage(page - 1));
        next.setOnAction(event -> showPage(page + 1));
        last.setOnAction(event -> showPage(lastPage()));
        box.getChildren().setAll(grid, pager);
        grid.setPlaceholder(new Label("Use File → Open to view a Parquet, ORC or Avro file."));
        pager.visibleProperty().bind(javafx.beans.binding.Bindings.isNotEmpty(grid.getColumns()));
        pager.managedProperty().bind(pager.visibleProperty());
    }

    private Runnable onColumnsChanged = () -> {};

    void setOnColumnsChanged(Runnable action) {
        onColumnsChanged = action;
    }

    boolean highlightColumn(String name) {
        TableColumn<List<String>, ?> match = null;
        for (var column : grid.getColumns()) {
            column.getStyleClass().remove("schema-match");
            if (name != null && name.equals(column.getUserData())) match = column;
        }
        if (match == null) return false;
        match.getStyleClass().add("schema-match");
        grid.scrollToColumn(match);
        return true;
    }

    public void initTable() {
        grid.getSelectionModel().clearSelection();
        grid.getColumns().clear();
        grid.setPlaceholder(new Label("No rows"));
    }

    public void refresh(List<String> showing, List<String> properties, int rowNumber,
                        int columnNumber, List<List<String>> data) {
        initTable();
        rows = data;
        pageSize = Constants.MAX_ROW_NUM;
        TableColumn<List<String>, String> numbers = new TableColumn<>("#");
        numbers.setSortable(false);
        numbers.setReorderable(false);
        numbers.setPrefWidth(Math.max(44, 16 + 8 * Integer.toString(rows.size()).length()));
        numbers.getStyleClass().add("row-number");
        numbers.setCellFactory(column -> new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : Integer.toString(start + getIndex() + 1));
            }
        });
        grid.getColumns().add(numbers);

        var types = VirtualDB.getInstance().getCommonData().getColumnToType();
        for (int i = 0; i < properties.size(); i++) {
            String name = properties.get(i);
            if (!showing.contains(name)) continue;
            int index = i;
            var column = new TableColumn<List<String>, String>();
            column.setUserData(name);
            Label title = new Label(name);
            title.getStyleClass().add("field-name");
            title.setTooltip(new Tooltip(name));
            Label type = new Label(types.getOrDefault(name, "").toUpperCase(Locale.ROOT));
            type.getStyleClass().add("field-type");
            VBox header = new VBox(2, title, type);
            header.setAlignment(Pos.CENTER_LEFT);
            column.setGraphic(header);
            column.setPrefWidth(Math.max(136, Math.min(280, 28 + name.length() * 9)));
            column.setSortable(false);
            column.setCellValueFactory(cell -> {
                String value = cell.getValue().get(index);
                return new ReadOnlyStringWrapper(value == null ? Constants.NULL : value);
            });
            grid.getColumns().add(column);
        }
        showPage(0);
        onColumnsChanged.run();
    }

    private int lastPage() {
        return Page.lastIndex(rows.size(), pageSize);
    }

    record Page(int from, int to) {
        static int lastIndex(int count, int size) {
            return Math.max(0, (count - 1) / size);
        }

        static Page at(int index, int count, int size) {
            if (index < 0 || index > lastIndex(count, size)) throw new IndexOutOfBoundsException(index);
            int offset = index * size;
            return new Page(offset, offset + Math.min(size, count - offset));
        }
    }

    private void showPage(int index) {
        Page window = Page.at(index, rows.size(), pageSize);
        page = index;
        start = window.from();
        int end = window.to();
        grid.getSelectionModel().clearSelection();
        grid.getItems().setAll(rows.subList(start, end));
        if (end > start) grid.scrollTo(0);
        range.setText(String.format(Locale.US, "%,d–%,d of %,d", end == 0 ? 0 : start + 1, end, rows.size()));
        current.setText((page + 1) + " / " + (lastPage() + 1));
        first.setDisable(page == 0);
        previous.setDisable(page == 0);
        next.setDisable(page == lastPage());
        last.setDisable(page == lastPage());
    }
}
