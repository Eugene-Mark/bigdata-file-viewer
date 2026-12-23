package org.eugene.ui;

import javafx.scene.shape.SVGPath;

enum ViewerIcon {
    FILE("M2 1 H10 L15 6 V17 H2 Z M10 1 V6 H15 M5 10 H12 M5 13 H10"),
    SCHEMA("M6 2 H4 Q3 2 3 4 V7 L1 9 L3 11 V14 Q3 16 4 16 H6 M12 2 H14 Q15 2 15 4 V7 L17 9 L15 11 V14 Q15 16 14 16 H12"),
    ANALYTICS("M1 16 H17 M4 12 V8 M9 12 V2 M14 12 V5"),
    FIRST("M6 1 L1 6 L6 11 M12 1 L7 6 L12 11"),
    LEFT("M6 1 L1 6 L6 11"),
    RIGHT("M1 1 L6 6 L1 11"),
    LAST("M1 1 L6 6 L1 11 M7 1 L12 6 L7 11"),
    UP("M1 6 L6 1 L11 6"),
    DOWN("M1 1 L6 6 L11 1");

    private final String path;

    ViewerIcon(String path) {
        this.path = path;
    }

    SVGPath create() {
        SVGPath icon = new SVGPath();
        icon.setContent(path);
        icon.getStyleClass().add("viewer-icon");
        return icon;
    }
}
