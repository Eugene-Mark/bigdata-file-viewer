package org.eugene.ui;

import javafx.css.PseudoClass;
import javafx.scene.control.Dialog;
import javafx.stage.Window;

final class ViewerDialog<T> extends Dialog<T> {
    ViewerDialog(Window owner, String title) {
        initOwner(owner);
        setTitle(title);
        var pane = getDialogPane();
        pane.getStyleClass().add("viewer-dialog");
        pane.getStylesheets().addAll(owner.getScene().getStylesheets());
        var dark = PseudoClass.getPseudoClass("dark");
        pane.pseudoClassStateChanged(dark, owner.getScene().getRoot().getPseudoClassStates().contains(dark));
    }
}
