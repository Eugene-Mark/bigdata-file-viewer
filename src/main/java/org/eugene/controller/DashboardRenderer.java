package org.eugene.controller;

import org.eugene.model.TableMeta;
import org.eugene.ui.Dashboard;

import java.util.Map;

public class DashboardRenderer {
    private Dashboard dashboard;

    public void clear() { dashboard.clear(); }

    public void setDashboard(Dashboard dashboard){
        this.dashboard = dashboard;
    }

    public void refreshMetaInfo(String schema, String path, TableMeta meta){
        dashboard.refresh(schema, path, meta);
    }

    public void refreshAggregationPane(String columnName, Map<String, String> keyToValue){
        dashboard.refreshAggregationPane(columnName, keyToValue);
    }

    public void refreshProportionPane(String columnName, Map<String, Integer> itemToCount){
        dashboard.refreshProportionPane(columnName, itemToCount);
    }
}
