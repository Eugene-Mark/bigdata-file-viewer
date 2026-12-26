package org.eugene.controller;

import org.eugene.ui.Table;

import java.util.List;

public class TableRenderer {
    private Table table;

    public void setTable(Table table){
        this.table = table;
    }

    public void refresh(List<String> showingList, List<String> propertyList, ViewerRows rows){
        table.refresh(showingList, propertyList, rows);
    }

}
