package org.eugene.controller;

import org.eugene.ui.Table;

import java.util.List;

public class TableRenderer {
    private Table table;

    public void clear() { table.clear(); }

    public void setTable(Table table){
        this.table = table;
    }

    public void refresh(List<String> names, ViewerRows rows){
        table.refresh(names, rows);
    }

}
