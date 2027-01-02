package org.eugene.ui;

import javafx.scene.shape.SVGPath;

enum ViewerIcon {
    EXPAND("M3 6 L8 1 L13 6 M3 10 L8 15 L13 10"),
    COLLAPSE("M3 1 L8 6 L13 1 M3 15 L8 10 L13 15"),
    COPY("M5 5 H16 V17 H5 Z M1 12 V1 H12"),
    DATASET("M1 4 C1 0 17 0 17 4 C17 8 1 8 1 4 V14 C1 18 17 18 17 14 V4 M1 9 C1 13 17 13 17 9"),
    FILES("M1 2 H17 V16 H1 Z M7 2 V16"),
    FILE("M3 1 H11 L15 5 V17 H3 Z M10 1 V6 H15 M6 10 H12 M6 13 H11"),
    FOLDER("M1 15 V3 H7 L9 5 H17 V15 Z"),
    REFRESH("M16 8 A7 7 0 1 0 15 13 M16 3 V8 H11"),
    OPEN("M1 14 V3 H7 L9 5 H16 V8 M1 15 L4 8 H19 L16 15 Z"),
    EXPORT("M9 1 V12 M5 8 L9 12 L13 8 M1 11 V16 H17 V11"),
    COLUMNS("M1 2 H17 V16 H1 Z M6 2 V16 M12 2 V16"),
    MOON("M16 11 A8 8 0 0 1 7 1 A8 8 0 1 0 16 11 Z"),
    SUN("M13 9 A4 4 0 1 1 5 9 A4 4 0 1 1 13 9 M9 0 V2 M9 16 V18 M0 9 H2 M16 9 H18 "
            + "M3 3 L4 4 M14 14 L15 15 M3 15 L4 14 M14 4 L15 3"),
    SCHEMA("M6 2 H4 Q3 2 3 4 V7 L1 9 L3 11 V14 Q3 16 4 16 H6 M12 2 H14 Q15 2 15 4 V7 L17 9 L15 11 V14 Q15 16 14 16 H12"),
    STATISTICS("M1 16 H17 M4 12 V8 M9 12 V2 M14 12 V5"),
    INSPECTOR("M1 2 H17 V16 H1 Z M11 2 V16 M11 7 H17 M11 11 H17"),
    FIRST("M6 1 L1 6 L6 11 M12 1 L7 6 L12 11"),
    LEFT("M6 1 L1 6 L6 11"),
    RIGHT("M1 1 L6 6 L1 11"),
    LAST("M1 1 L6 6 L1 11 M7 1 L12 6 L7 11");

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
