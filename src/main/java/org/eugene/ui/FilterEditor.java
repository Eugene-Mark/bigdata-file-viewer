package org.eugene.ui;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import org.fxmisc.richtext.CodeArea;

import java.util.List;

/** Keep keyboard focus in the editor while the column picker is visible. */
final class FilterEditor extends CodeArea {
    private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
    private static final PseudoClass DARK = PseudoClass.getPseudoClass("dark");
    private final Popup popup = new Popup();
    private final VBox choices = new VBox();
    private List<String> columns = List.of();
    private FilterSyntax.Completion completion;
    private int selected;
    private boolean queued;
    private boolean suggest;

    FilterEditor(Runnable apply, Runnable clearFilter) {
        getStyleClass().add("filter-editor");
        setMinWidth(40);
        setAccessibleText("Filter all rows");
        var hint = new Label("Enter a condition without WHERE");
        hint.setMouseTransparent(true);
        hint.getStyleClass().add("filter-hint");
        setPlaceholder(hint, Pos.CENTER_LEFT);
        Tooltip.install(this, new Tooltip("Ctrl+Space: columns    Tab: complete    Enter: apply    Shift+Enter: new line"));
        choices.getStyleClass().add("column-choices");
        choices.getStylesheets().add(getClass().getResource("/viewer.css").toExternalForm());
        popup.getContent().add(choices);
        popup.setAutoHide(true);
        popup.setHideOnEscape(false);
        popup.setConsumeAutoHidingEvents(false);
        setPrefHeight(34);
        setMinHeight(USE_PREF_SIZE);
        setMaxHeight(USE_PREF_SIZE);
        plainTextChanges().subscribe(change -> {
            suggest = !change.getInserted().isEmpty();
            popup.hide();
            if (queued) return;
            queued = true;
            // 等待文本、光标和选区完成同一次更新，再设置样式和计算补全。
            Platform.runLater(() -> {
                queued = false;
                setPrefHeight(34 + 19 * Math.min(3, getParagraphs().size() - 1));
                if (getLength() > 0) setStyleSpans(0, FilterSyntax.highlight(getText()));
                if (suggest) showChoices(false);
            });
        });
        caretPositionProperty().addListener((o, before, after) -> popup.hide());
        focusedProperty().addListener((o, before, focused) -> {
            if (!focused) dismiss();
        });
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            var key = event.getCode();
            if (event.isControlDown() && key == KeyCode.SPACE) {
                dismiss();
                showChoices(true);
            } else if (popup.isShowing() && (key == KeyCode.DOWN || key == KeyCode.UP)) {
                select(selected + (key == KeyCode.DOWN ? 1 : -1));
            } else if (popup.isShowing() && key == KeyCode.TAB && !event.isShiftDown()) {
                accept();
            } else if (key == KeyCode.ENTER) {
                dismiss();
                if (event.isShiftDown()) {
                    replaceSelection("\n");
                    requestFollowCaret();
                } else {
                    apply.run();
                }
            } else if (key == KeyCode.ESCAPE) {
                if (popup.isShowing()) dismiss();
                else clearFilter.run();
            } else return;
            event.consume();
        });
    }

    void reset(List<String> names) {
        dismiss();
        columns = List.copyOf(names);
        clear();
        getUndoManager().forgetHistory();
    }

    private void dismiss() {
        suggest = false;
        popup.hide();
    }

    private void showChoices(boolean manual) {
        if (!isFocused() || getSelection().getLength() != 0 || getScene() == null
                || getScene().getWindow() == null || !getScene().getWindow().isShowing()) return;
        completion = FilterSyntax.complete(getText(), getCaretPosition(), columns, manual);
        if (completion == null) return;
        choices.getChildren().clear();
        choices.pseudoClassStateChanged(DARK, getScene().getRoot().getPseudoClassStates().contains(DARK));
        for (int i = 0; i < completion.names().size(); i++) {
            int index = i;
            var row = new Label(completion.names().get(i));
            row.setMaxWidth(Double.MAX_VALUE);
            row.setOnMouseEntered(event -> select(index));
            row.setOnMousePressed(event -> {
                select(index);
                accept();
                event.consume();
            });
            choices.getChildren().add(row);
        }
        select(0);
        var bounds = localToScreen(getBoundsInLocal());
        if (bounds == null) return;
        double x = getCaretBounds().map(b -> b.getMinX()).orElse(bounds.getMinX());
        popup.show(this, Math.max(bounds.getMinX(), Math.min(x, bounds.getMaxX() - 240)), bounds.getMaxY() + 2);
    }

    private void select(int index) {
        selected = Math.floorMod(index, choices.getChildren().size());
        for (int i = 0; i < choices.getChildren().size(); i++) {
            choices.getChildren().get(i).pseudoClassStateChanged(SELECTED, i == selected);
        }
    }

    private void accept() {
        String name = completion.names().get(selected);
        replaceText(completion.start(), completion.end(), completion.insertion(name));
        dismiss();
        requestFollowCaret();
        requestFocus();
    }
}
