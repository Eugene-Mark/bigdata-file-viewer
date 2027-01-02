package org.eugene.ui;

import javafx.beans.InvalidationListener;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Pos;
import javafx.concurrent.Task;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.control.ButtonType;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.stage.WindowEvent;
import org.eugene.controller.ViewerRows;
import org.eugene.core.parquet.filter.FilterSession;
import org.eugene.core.parquet.filter.DuckDbFilterEngine;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.input.MouseButton;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.eugene.persistent.VirtualDB;

import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;

public class Table {
    private final TableView<List<String>> grid = new TableView<>();
    private final Map<String, ColumnFormat> formats = new HashMap<>();
    private final Map<String, Integer> indexes = new HashMap<>();
    private final Map<String, Label> sortArrows = new HashMap<>();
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
    private int pageSize = 1000;
    private final MenuButton sizeButton = new MenuButton("1,000");
    private long start;
    private final FilterBar filter = new FilterBar(this::displayFilter, this::clearDraft);
    private boolean showingFilter;
    final StatisticsPane statistics = new StatisticsPane(this::markStatisticsColumn, filter::addCondition);

    private void markStatisticsColumn(String name) {
        // Keep a selection made in this column, including deliberate multi-cell ranges.
        var selection = grid.getSelectionModel();
        if (name != null && !selection.isEmpty() && selection.getSelectedCells().stream().noneMatch(
                pos -> pos.getTableColumn() != null && name.equals(pos.getTableColumn().getUserData()))) {
            selection.clearSelection();
        }
        for (var column : grid.getColumns()) {
            column.getStyleClass().remove("statistics-match");
            if (name != null && name.equals(column.getUserData())) {
                column.getStyleClass().add("statistics-match");
            }
        }
    }

    public Table(Stage stage) {
        stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> {
            cancelRead();
            filter.open(null, List.of());
            statistics.close();
            reader.shutdownNow();
        });
        grid.setMinSize(0, 0);
        grid.getSelectionModel().setCellSelectionEnabled(true);
        GridCopy.install(grid, this::cellActions);
        var selected = grid.getSelectionModel().getSelectedCells();
        selected.addListener((InvalidationListener) change -> {
            if (selected.size() != 1) return;
            var column = selected.get(0).getTableColumn();
            if (column != null && column.getUserData() instanceof String name) statistics.select(name);
        });
        grid.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_CLICKED, event -> {
            if (event.getButton() != MouseButton.PRIMARY || !event.isStillSincePress()) return;
            for (var node = event.getPickResult().getIntersectedNode(); node != null; node = node.getParent()) {
                if (node instanceof javafx.scene.control.skin.TableColumnHeader header
                        && header.getTableColumn() != null && header.getTableColumn().getUserData() instanceof String name) {
                    statistics.select(name);
                    filter.sort(name);
                    return;
                }
            }
        });
    }

    private List<MenuItem> cellActions(int row, String name) {
        var actions = new java.util.ArrayList<MenuItem>();
        var format = formats.get(name);
        String raw = grid.getItems().get(row).get(indexes.get(name));
        if (raw != null && !raw.equals(format.display(raw))) {
            var copy = new MenuItem("Copy Formatted Value");
            copy.setOnAction(e -> ExplorerSupport.copy(format.display(raw)));
            actions.add(copy);
        }
        actions.addAll(filterActions(row, name));
        return actions;
    }

    private List<MenuItem> filterActions(int row, String name) {
        if (rows == null || !rows.supportsTypedExport()) return List.of();
        int index = rows.parquetSchema().getFieldIndex(name);
        var field = rows.parquetSchema().getType(index);
        String raw = grid.getItems().get(row).get(index);
        if (raw != null && !QuickFilter.supported(field)) return List.of();
        var include = new MenuItem("Filter by This Value");
        var exclude = new MenuItem("Exclude This Value");
        boolean filtered = showingFilter;
        include.setOnAction(e -> filter.addCondition(QuickFilter.cell(field, raw, filtered, false)));
        exclude.setOnAction(e -> filter.addCondition(QuickFilter.cell(field, raw, filtered, true)));
        return List.of(include, exclude);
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
        for (int size : List.of(100, 500, 1000, 5000, 10000)) {
            var option = new MenuItem(String.format(Locale.US, "%,d", size));
            option.setOnAction(event -> changePageSize(size));
            sizeButton.getItems().add(option);
        }
        var custom = new MenuItem("Custom…");
        custom.setOnAction(event -> choosePageSize(grid.getScene().getWindow()));
        sizeButton.getItems().add(custom);
        sizeButton.setAccessibleText("Rows per page");
        var caption = new Label("Rows per page");
        caption.setLabelFor(sizeButton);
        HBox pager = new HBox(6, range, cancel, spacer, caption, sizeButton, first, previous, current, total, next, last);
        caption.visibleProperty().bind(pager.widthProperty().greaterThan(660));
        caption.managedProperty().bind(caption.visibleProperty());
        sizeButton.visibleProperty().bind(pager.widthProperty().greaterThan(480));
        sizeButton.managedProperty().bind(sizeButton.visibleProperty());
        range.setMinWidth(0);
        pager.getStyleClass().add("pager");
        first.setAccessibleText("First page");
        previous.setAccessibleText("Previous page");
        next.setAccessibleText("Next page");
        last.setAccessibleText("Last page");
        first.setOnAction(event -> showPage(0));
        previous.setOnAction(event -> showPage(requested - 1));
        next.setOnAction(event -> showPage(requested + 1));
        last.setOnAction(event -> showPage(lastPage()));
        box.getChildren().setAll(filter, grid, pager);
        clear();
        pager.visibleProperty().bind(javafx.beans.binding.Bindings.isNotEmpty(grid.getColumns()));
        pager.managedProperty().bind(pager.visibleProperty());
    }

    BooleanBinding noFile() {
        return Bindings.isEmpty(grid.getColumns());
    }

    BooleanBinding exportBlocked() {
        return noFile().or(filter.exportBlockedProperty());
    }

    FilterSession.Snapshot exportFilter() {
        return filter.active() ? filter.snapshot() : null;
    }

    BooleanBinding noUnfilteredFile() {
        return noFile().or(filter.activeProperty());
    }

    private void resetFilter() {
        filter.open(null, List.of());
        showingFilter = false;
        sizeButton.setDisable(false);
        sizeButton.setText(String.format(Locale.US, "%,d", pageSize));
        current.setDisable(false);
    }

    private final Label emptyHint = new Label("Drop a file or folder here, or choose Open File or Open Folder");

    void bindFolderHint(javafx.beans.value.ObservableBooleanValue showing) {
        emptyHint.setWrapText(true);
        emptyHint.textProperty().bind(Bindings.when(showing)
                .then("Select a file on the left to view its data")
                .otherwise("Drop a file or folder here, or choose Open File or Open Folder"));
    }

    public void clear() {
        resetFilter();
        statistics.load(null, List.of());
        cancelRead();
        grid.getItems().clear();
        initTable();
        rows = null;
        start = page = requested = 0;
        grid.setPlaceholder(emptyHint);
    }

    void choosePageSize(Window owner) {
        var dialog = new ViewerDialog<Integer>(owner, "Rows per Page");
        var input = new TextField(Integer.toString(pageSize));
        input.setAccessibleText("Rows per page");
        var pane = dialog.getDialogPane();
        pane.setContent(new VBox(10, new Label("Rows per page"), input));
        var apply = new ButtonType("Apply", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().addAll(apply, ButtonType.CANCEL);
        pane.lookupButton(apply).disableProperty().bind(Bindings.createBooleanBinding(
                () -> parseSize(input.getText()) == 0, input.textProperty()));
        dialog.setResultConverter(button -> button == apply ? parseSize(input.getText()) : null);
        dialog.showAndWait().ifPresent(this::changePageSize);
    }

    static int parseSize(String text) {
        try {
            return Math.max(0, Integer.parseInt(text.strip()));
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private void changePageSize(int size) {
        if (size != pageSize) showPage(start / size, size);
    }

    private Runnable onColumnsChanged = () -> {};

    void setOnColumnsChanged(Runnable action) {
        onColumnsChanged = action;
    }

    boolean highlightColumn(String name) {
        TableColumn<List<String>, ?> match = null;
        for (var column : grid.getColumns()) {
            column.getStyleClass().remove("schema-match");
            if (column.isVisible() && name != null && name.equals(column.getUserData())) match = column;
        }
        if (match == null) return false;
        match.getStyleClass().add("schema-match");
        grid.scrollToColumn(match);
        return true;
    }

    private void initTable() {
        sortArrows.clear();
        formats.clear();
        indexes.clear();
        grid.getSelectionModel().clearSelection();
        grid.getColumns().clear();
        grid.setPlaceholder(new Label("No rows"));
    }

    void selectColumns(List<String> names) {
        var selected = new HashSet<>(names);
        if (selected.isEmpty()) return;
        grid.getSelectionModel().clearSelection();
        for (var column : grid.getColumns()) {
            if (column.getUserData() instanceof String name) column.setVisible(selected.contains(name));
        }
        onColumnsChanged.run();
    }

    public void refresh(List<String> names, ViewerRows data) {
        cancelRead();
        grid.getItems().clear();
        start = page = 0;
        initTable();
        rows = data;
        resetFilter();
        if (data.supportsTypedExport()) filter.open(data, names);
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
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            int index = i;
            var column = new TableColumn<List<String>, String>();
            column.setUserData(name);
            if (data.dataset() != null && name.equals(data.dataset().sourceColumn())) column.setVisible(false);
            Label title = new Label(name);
            title.getStyleClass().add("field-name");
            Label type = new Label(types.getOrDefault(name, "").toUpperCase(Locale.ROOT));
            type.getStyleClass().add("field-type");
            VBox header = new VBox(2, title, type);
            header.setAlignment(Pos.CENTER_LEFT);
            column.setGraphic(header);
            column.setPrefWidth(Math.max(136, Math.min(280, 28 + name.length() * 9)));
            column.setSortable(false);
            var field = data.supportsTypedExport() ? data.parquetSchema().getType(index) : null;
            var format = new ColumnFormat(type.getText(), field);
            formats.put(name, format);
            indexes.put(name, index);
            if (data.supportsTypedExport()) {
                var arrow = new Label();
                arrow.getStyleClass().add("sort-arrow");
                arrow.visibleProperty().bind(arrow.textProperty().isNotEmpty());
                arrow.managedProperty().bind(arrow.visibleProperty());
                title.setGraphic(arrow);
                title.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
                sortArrows.put(name, arrow);
            }
            title.setTooltip(new Tooltip(name + (data.supportsTypedExport() ? " · Click to sort" : "")
                    + " · Right-click to format"));
            column.setContextMenu(new ColumnMenu(column, format, () -> {
                boolean temporal = format.epoch() || format.style != ColumnFormat.Style.ORIGINAL;
                if (temporal && column.getWidth() < 320) column.setPrefWidth(320);
                title.setText(name + (format.mode != ColumnFormat.Mode.ORIGINAL || temporal || format.wrap
                        || format.grouping || format.whitespace ? "  •" : ""));
                grid.refresh();
            }));
            column.setCellFactory(ignored -> {
                var cell = new FormattedCell(format);
                cell.setOnMouseClicked(event -> {
                    if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 2
                            || cell.isEmpty() || !event.isStillSincePress()) return;
                    int row = cell.getIndex();
                    if (row < 0 || row >= grid.getItems().size()) return;
                    // Use the source index even after hiding or reordering columns.
                    String value = grid.getItems().get(row).get(index);
                    CellInspector.show(grid.getScene().getWindow(), start + row + 1, name,
                            type.getText(), value, format, rows.supportsTypedExport() ? rows : null);
                });
                return cell;
            });
            column.setCellValueFactory(cell -> {
                String value = cell.getValue().get(index);
                return new ReadOnlyStringWrapper(value);
            });
            grid.getColumns().add(column);
        }
        if (data.supportsTypedExport()) statistics.load(data, names);
        else statistics.load(null, List.of());
        showPage(0);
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
        if (filter.active()) return Math.max(0, filter.snapshot().pageCount() - 1);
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
        if (filter.active()) {
            if (index < 0 || index >= filter.snapshot().pageCount()) return;
            requested = index;
            filter.page(index + 1);
        } else {
            showPage(index, pageSize);
        }
    }

    private void showPage(long index, int limit) {
        Page window = Page.at(index, rows.size(), limit);
        cancelRead();
        ViewerRows source = rows;
        var task = new Task<List<List<String>>>() {
            @Override protected List<List<String>> call() throws Exception {
                return source.read(window.from(), limit);
            }
        };
        pending = task;
        requested = limit == pageSize ? index : page;
        updatePager();
        if (limit != pageSize) range.setText("Updating page size…");
        task.setOnSucceeded(event -> {
            // A newer page or file may have superseded an already completed task.
            if (pending != task) return;
            pending = null;
            // Commit size and page together so cancellation leaves the previous page usable.
            pageSize = limit;
            sizeButton.setText(String.format(Locale.US, "%,d", limit));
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

    private void clearDraft() {
        if (rows != null && (page != 0 || requested != 0)) showPage(0);
    }

    private void displayFilter(FilterSession.Snapshot event) {
        var sort = event.sort();
        sortArrows.forEach((name, arrow) -> arrow.setText(sort != null && name.equals(sort.column())
                ? (sort.descending() ? "↓" : "↑") : ""));
        statistics.filter(event);
        if (event.state() == FilterSession.State.CANCELLED) {
            showingFilter = false;
            sizeButton.setDisable(false);
            sizeButton.setText(String.format(Locale.US, "%,d", pageSize));
            current.setDisable(false);
            grid.getItems().clear();
            grid.setPlaceholder(new Label("No rows"));
            start = page = requested = 0;
            showPage(0, pageSize);
            return;
        }
        if (!showingFilter) {
            showingFilter = true;
            cancelRead();
            cancel.setVisible(false);
            sizeButton.setText(Integer.toString(DuckDbFilterEngine.PREVIEW_ROWS));
            sizeButton.setDisable(true);
        }
        var state = event.state();
        boolean paging = state == FilterSession.State.PAGING;
        if (!paging) {
            page = requested = Math.max(0, event.number() - 1);
            start = page * DuckDbFilterEngine.PREVIEW_ROWS;
            grid.getSelectionModel().clearSelection();
            if (event.page() == null) grid.getItems().clear();
            else {
                grid.getItems().setAll(event.page().rows());
                grid.scrollTo(0);
            }
            grid.setPlaceholder(new Label(switch (state) {
                case FAILED -> sort == null ? "Check the condition above and try again" : "Could not sort rows";
                case PREVIEWING, INDEXING -> sort == null ? "Searching…" : "Sorting…";
                default -> "No matching rows";
            }));
        }
        boolean known = event.count() >= 0;
        boolean canPage = event.pageCount() > 0;
        range.setText(paging ? "Loading page " + (requested + 1) + "…" :
                known ? String.format(Locale.US, event.expression().isEmpty() ? "%,d–%,d of %,d" : "%,d–%,d of %,d matches",
                        canPage ? start + 1 : 0, start + grid.getItems().size(), event.count())
                        : state == FilterSession.State.INDEXING ? grid.getItems().size() + " preview rows" : "");
        current.setDisable(!canPage);
        current.setText(canPage ? Long.toString(requested + 1) : known ? "0" : "–");
        current.setPrefColumnCount(Math.max(3, Long.toString(event.pageCount()).length()));
        total.setText(known ? "/ " + event.pageCount() : "/ –");
        first.setDisable(!canPage || requested == 0);
        previous.setDisable(first.isDisable());
        next.setDisable(!canPage || requested == lastPage());
        last.setDisable(next.isDisable());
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
