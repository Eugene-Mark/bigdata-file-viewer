package org.eugene.ui;

import javafx.css.PseudoClass;
import javafx.scene.control.TableCell;
import javafx.scene.shape.Rectangle;

import java.math.BigDecimal;
import java.util.List;

final class FormattedCell extends TableCell<List<String>, String> {
    private static final PseudoClass MISSING = PseudoClass.getPseudoClass("missing");
    private static final PseudoClass EMPTY_TEXT = PseudoClass.getPseudoClass("empty-text");
    private final ColumnFormat format;
    private Rectangle bar;
    private double origin, end;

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
        origin = end = 0;
        if (!empty && raw != null && format.bars && format.range != null) {
            try {
                end = format.range.position(new BigDecimal(raw));
                origin = format.range.position(BigDecimal.ZERO);
            } catch (NumberFormatException ignored) {
                // Non-finite values have no position on a finite scale.
            }
        }
        requestLayout();
    }

    @Override protected double computePrefHeight(double width) {
        if (!isWrapText() || getTableColumn() == null) return super.computePrefHeight(width);
        return Math.min(240, Math.max(31, super.computePrefHeight(getTableColumn().getWidth())));
    }

    @Override protected void layoutChildren() {
        super.layoutChildren();
        if (origin == end) {
            if (bar != null) bar.setVisible(false);
            return;
        }
        if (bar == null) {
            bar = new Rectangle();
            bar.setManaged(false);
            bar.setMouseTransparent(true);
            bar.getStyleClass().add("data-bar");
        }
        if (!getChildren().contains(bar)) getChildren().add(0, bar);
        bar.setVisible(true);
        double span = Math.max(0, getWidth() - 12);
        bar.setX(6 + span * Math.min(origin, end));
        bar.setY(4);
        bar.setWidth(span * Math.abs(end - origin));
        bar.setHeight(Math.max(0, getHeight() - 9));
    }
}
