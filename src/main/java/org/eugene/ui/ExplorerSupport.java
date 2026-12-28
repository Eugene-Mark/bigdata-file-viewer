package org.eugene.ui;

import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import org.fxmisc.richtext.Caret;
import org.fxmisc.richtext.StyleClassedTextArea;

final class ExplorerSupport {
    private ExplorerSupport() {}

    static StyleClassedTextArea jsonArea(String label) {
        var json = new StyleClassedTextArea();
        json.getStyleClass().add("schema");
        json.setAccessibleText(label);
        json.setEditable(false);
        json.setShowCaret(Caret.CaretVisibility.OFF);
        MenuItem copySelection = new MenuItem("Copy");
        copySelection.setOnAction(event -> json.copy());
        copySelection.disableProperty().bind(javafx.beans.binding.Bindings.createBooleanBinding(
                () -> json.getSelection().getLength() == 0, json.selectionProperty()));
        MenuItem selectAll = new MenuItem("Select all");
        selectAll.setOnAction(event -> json.selectAll());
        json.setContextMenu(new ContextMenu(copySelection, selectAll));
        return json;
    }

    static void renderJson(StyleClassedTextArea json, String formatted) {
        json.replaceText(formatted);
        json.setStyleSpans(0, JsonStyles.highlight(formatted));
        json.getUndoManager().forgetHistory();
        json.moveTo(0);
        json.requestFollowCaret();
    }

    static Button action(String label, ViewerIcon icon, Runnable action) {
        Button button = new Button(null, icon.create());
        button.setAccessibleText(label);
        button.setTooltip(new Tooltip(label));
        button.setOnAction(e -> action.run());
        return button;
    }

    static void expandAll(TreeItem<?> root, boolean expanded) {
        if (root == null) return;
        for (var child : root.getChildren()) {
            child.setExpanded(expanded);
            expandAll(child, expanded);
        }
    }

    static void copy(String value) {
        ClipboardContent content = new ClipboardContent();
        content.putString(value);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
