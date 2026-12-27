package org.eugene.ui;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.concurrent.Task;
import javafx.scene.control.TextField;
import javafx.stage.WindowEvent;
import org.eugene.controller.ViewerRows;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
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
    private final TextField current = new TextField();
    private final Label total = new Label();
    private final Button cancel = new Button("Cancel");
    private final ExecutorService reader = Executors.newSingleThreadExecutor(job -> {
        var thread = new Thread(job, "viewer-page");
        thread.setDaemon(true);
        return thread;
    });
    private Task<List<List<String>>> pending;
    private final Button first = new Button(null, ViewerIcon.FIRST.create());
    private final Button previous = new Button(null, ViewerIcon.LEFT.create());
    private final Button next = new Button(null, ViewerIcon.RIGHT.create());
    private final Button last = new Button(null, ViewerIcon.LAST.create());
    private ViewerRows rows;
    private long page;
    private long requested;
    private int pageSize;
    private long start;

    public Table(Stage stage, Renderer renderer) {
        stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> {
            cancelRead();
            reader.shutdownNow();
        });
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
        current.setPrefColumnCount(4);
        current.setAccessibleText("Page number");
        current.setTooltip(new Tooltip("Enter a page number and press Return"));
        current.setAlignment(Pos.CENTER_RIGHT);
        current.setOnAction(event -> {
            try {
                long number = Long.parseLong(current.getText().trim());
                if (number > 0 && number <= lastPage() + 1) {
                    showPage(number - 1);
                    return;
                }
            } catch (NumberFormatException ignored) {
                // Restore the active page below.
            }
            current.setText(Long.toString(requested + 1));
            Notifier.error("Enter a page number between 1 and " + (lastPage() + 1));
        });
        cancel.setVisible(false);
        cancel.managedProperty().bind(cancel.visibleProperty());
        cancel.setOnAction(event -> {
            cancelRead();
            updatePager();
        });
        HBox pager = new HBox(6, range, cancel, spacer, first, previous, current, total, next, last);
        pager.getStyleClass().add("pager");
        first.setAccessibleText("First page");
        previous.setAccessibleText("Previous page");
        next.setAccessibleText("Next page");
        last.setAccessibleText("Last page");
        first.setOnAction(event -> showPage(0));
        previous.setOnAction(event -> showPage(requested - 1));
        next.setOnAction(event -> showPage(requested + 1));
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

    public void refresh(List<String> showing, List<String> properties, ViewerRows data) {
        long offset = rows == data ? start : 0;
        cancelRead();
        grid.getItems().clear();
        start = page = 0;
        initTable();
        rows = data;
        pageSize = Constants.MAX_ROW_NUM;
        TableColumn<List<String>, String> numbers = new TableColumn<>("#");
        numbers.setSortable(false);
        numbers.setReorderable(false);
        numbers.setPrefWidth(Math.max(44, 16 + 8 * Long.toString(rows.size()).length()));
        numbers.getStyleClass().add("row-number");
        numbers.setCellFactory(column -> new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : Long.toString(start + getIndex() + 1));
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
        showPage(offset / pageSize);
        onColumnsChanged.run();
    }

    Page displayedPage() {
        return new Page(start, start + grid.getItems().size());
    }

    List<String> visibleColumns() {
        return grid.getVisibleLeafColumns().stream().map(column -> column.getUserData())
                .filter(String.class::isInstance).map(String.class::cast).toList();
    }

    private long lastPage() {
        return Page.lastIndex(rows.size(), pageSize);
    }

    record Page(long from, long to) {
        static long lastIndex(long count, int size) {
            return Math.max(0, (count - 1) / size);
        }

        static Page at(long index, long count, int size) {
            if (index < 0 || index > lastIndex(count, size)) throw new IndexOutOfBoundsException(index);
            long offset = index * size;
            return new Page(offset, offset + Math.min(size, count - offset));
        }
    }

    private void cancelRead() {
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
    }

    private void showPage(long index) {
        Page window = Page.at(index, rows.size(), pageSize);
        cancelRead();
        ViewerRows source = rows;
        int limit = pageSize;
        var task = new Task<List<List<String>>>() {
            @Override protected List<List<String>> call() throws Exception {
                return source.read(window.from(), limit);
            }
        };
        pending = task;
        requested = index;
        updatePager();
        task.setOnSucceeded(event -> {
            // A newer page or file may have superseded an already completed task.
            if (pending != task) return;
            pending = null;
            page = index;
            start = window.from();
            grid.getSelectionModel().clearSelection();
            grid.getItems().setAll(task.getValue());
            if (window.to() > start) grid.scrollTo(0);
            updatePager();
        });
        task.setOnFailed(event -> {
            if (pending != task) return;
            pending = null;
            updatePager();
            Notifier.error("Could not read page " + (index + 1) + ". " + task.getException());
        });
        reader.execute(task);
    }

    private void updatePager() {
        if (pending == null) requested = page;
        boolean empty = grid.getItems().isEmpty();
        if (pending != null) {
            range.setText("Loading page " + (requested + 1) + "…");
        } else if (empty && rows.size() > 0) {
            range.setText("Press Return to retry");
        } else {
            range.setText(String.format(Locale.US, "%,d–%,d of %,d",
                    empty ? 0 : start + 1, start + grid.getItems().size(), rows.size()));
        }
        cancel.setVisible(pending != null);
        current.setText(Long.toString(requested + 1));
        current.setPrefColumnCount(Math.max(3, Long.toString(lastPage() + 1).length()));
        total.setText("/ " + (lastPage() + 1));
        first.setDisable(requested == 0);
        previous.setDisable(requested == 0);
        next.setDisable(requested == lastPage());
        last.setDisable(requested == lastPage());
    }
}
