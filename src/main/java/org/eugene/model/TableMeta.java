package org.eugene.model;

public class TableMeta {
    private int row;
    private int column;
    private ParquetLayout parquetLayout;

    public ParquetLayout getParquetLayout() {
        return parquetLayout;
    }

    public void setParquetLayout(ParquetLayout layout) {
        parquetLayout = layout;
    }

    public int getRow(){
        return row;
    }

    public void setRow(int row){
        this.row = row;
    }

    public int getColumn(){
        return column;
    }

    public void setColumn(int column){
        this.column = column;
    }
}
