package org.eugene.controller;

import org.eugene.model.TableMeta;
import org.eugene.ui.Dashboard;

public class DashboardRenderer {
    private Dashboard dashboard;

    public void clear() { dashboard.clear(); }

    public void setDashboard(Dashboard dashboard){
        this.dashboard = dashboard;
    }

    public void refreshMetaInfo(String schema, String path, TableMeta meta, ViewerRows source){
        dashboard.refresh(schema, path, meta, source);
    }
}
