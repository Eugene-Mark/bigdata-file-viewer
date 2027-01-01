package org.eugene.ui;

import javafx.css.PseudoClass;
import javafx.scene.control.TableCell;

import java.util.List;

final class FormattedCell extends TableCell<List<String>, String> {
    private static final PseudoClass MISSING = PseudoClass.getPseudoClass("missing");
    private static final PseudoClass EMPTY_TEXT = PseudoClass.getPseudoClass("empty-text");
    private final ColumnFormat format;

    FormattedCell(ColumnFormat format) {
        this.format = format;
        setWrapText(format.wrap);
        setMinHeight(31);
    }

    @Override protected void updateItem(String raw, boolean empty) {
        super.updateItem(raw, empty);
        setWrapText(format.wrap);
        pseudoClassStateChanged(MISSING, !empty && raw == null);
        pseudoClassStateChanged(EMPTY_TEXT, !empty && "".equals(raw));
        String text = empty ? null : format.display(raw);
        // Keep virtualized cells bounded. Copy and the inspector still receive the full value.
        if (text != null && text.length() > 4096) text = text.substring(0, 4096) + "…";
        setText(text);
    }

    @Override protected double computePrefHeight(double width) {
        if (!isWrapText() || getTableColumn() == null) return super.computePrefHeight(width);
        return Math.min(240, Math.max(31, super.computePrefHeight(getTableColumn().getWidth())));
    }
}
