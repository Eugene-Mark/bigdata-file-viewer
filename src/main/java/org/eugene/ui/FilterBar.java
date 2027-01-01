package org.eugene.ui;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.eugene.core.parquet.filter.FilterSession;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static org.eugene.core.parquet.filter.FilterSession.State.*;

/** Full-file predicates for the local Parquet grid. */
final class FilterBar extends VBox {
    private final Button apply = new Button("Apply");
    private final Button reset = new Button("Clear");
    private final FilterEditor input = new FilterEditor(apply::fire, reset::fire);
    private final Label status = new Label();
    private final ReadOnlyBooleanWrapper active = new ReadOnlyBooleanWrapper();
    private final ReadOnlyBooleanWrapper exportBlocked = new ReadOnlyBooleanWrapper();
    private final Consumer<FilterSession.Snapshot> display;
    private FilterSession session;

    FilterBar(Consumer<FilterSession.Snapshot> display, Runnable clearDraft) {
        this.display = display;
        getStyleClass().add("filter-bar");
        managedProperty().bind(visibleProperty());
        setVisible(false);
        var caption = new Label("Filter");
        caption.setLabelFor(input);
        caption.visibleProperty().bind(widthProperty().greaterThan(440));
        caption.managedProperty().bind(caption.visibleProperty());
        input.setId("filter-condition");
        HBox.setHgrow(input, Priority.ALWAYS);
        apply.setId("filter-apply");
        apply.getStyleClass().add("filter-primary");
        apply.disableProperty().bind(Bindings.createBooleanBinding(() -> input.getText().isBlank(), input.textProperty()));
        apply.setOnAction(event -> {
            if (!input.getText().isBlank()) session.apply(input.getText().strip());
        });
        reset.setId("filter-reset");
        reset.setOnAction(event -> {
            input.clear();
            input.requestFocus();
        });
        input.textProperty().addListener((o, before, after) -> {
            if (session == null) return;
            if (after.isBlank()) {
                if (active.get()) session.cancel();
                else if (!before.isBlank()) clearDraft.run();
            } else if (active.get()) {
                describe(session.snapshot());
            }
        });
        var line = new HBox(8, caption, input, apply, reset);
        line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        status.setId("filter-status");
        status.setMinWidth(0);
        status.setMaxWidth(Double.MAX_VALUE);
        status.managedProperty().bind(status.visibleProperty());
        status.visibleProperty().bind(active);
        getChildren().addAll(line, status);
    }

    void addCondition(String condition) {
        if (session == null) return;
        String expression = QuickFilter.append(input.getText(), condition);
        if (expression.length() > 8192 || expression.indexOf(0) >= 0) {
            Notifier.warn("Cannot add this value. A filter allows up to 8,192 characters and no NUL characters.");
            return;
        }
        input.replaceText(expression);
        input.moveTo(input.getLength());
        input.requestFollowCaret();
        apply.fire();
    }

    void open(Path file, List<String> names) {
        if (session != null) session.close();
        session = null;
        active.set(false);
        exportBlocked.set(false);
        input.reset(names);
        reset.setText("Clear");
        session = file == null ? null : new FilterSession(file, Platform::runLater, event -> {
            if (event.state() == CLOSED) return;
            active.set(event.state() != CANCELLED);
            exportBlocked.set(active.get() && event.state() != READY);
            describe(event);
            display.accept(event);
        });
        setVisible(session != null);
    }

    ReadOnlyBooleanProperty activeProperty() { return active.getReadOnlyProperty(); }
    ReadOnlyBooleanProperty exportBlockedProperty() { return exportBlocked.getReadOnlyProperty(); }
    boolean active() { return active.get(); }
    FilterSession.Snapshot snapshot() { return session.snapshot(); }
    void page(long number) { session.page(number); }

    private void describe(FilterSession.Snapshot event) {
        boolean busy = event.state() == PREVIEWING || event.state() == INDEXING || event.state() == PAGING;
        reset.setText(busy ? "Cancel" : "Clear");
        String message = switch (event.state()) {
            case PREVIEWING -> "Searching all rows…";
            case INDEXING -> "Showing preview  ·  Counting all matches…";
            case READY -> String.format(Locale.US, "%,d %s in entire file", event.count(),
                    event.count() == 1 ? "match" : "matches");
            case PAGING -> "Loading matching rows…";
            case FAILED -> "Filter failed  ·  " + event.error().getMessage();
            default -> "";
        };
        if (!input.getText().strip().equals(event.expression()) && event.state() != FAILED) {
            message += "  ·  Applied: " + event.expression();
        }
        status.setText(message.lines().findFirst().orElse(""));
        var detail = new Tooltip(message);
        detail.setWrapText(true);
        detail.setMaxWidth(520);
        status.setTooltip(detail);
        status.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("error"), event.state() == FAILED);
    }
}
