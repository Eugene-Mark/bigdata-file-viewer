package org.eugene.controller;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;

import org.apache.commons.lang3.SystemUtils;
import org.apache.hadoop.fs.Path;
import org.eugene.config.Config;
import org.eugene.core.common.AWSS3Reader;
import org.eugene.model.CommonData;
import org.eugene.persistent.PhysicalDB;
import org.eugene.persistent.VirtualDB;
import org.eugene.ui.Constants;
import org.eugene.ui.Dashboard;
import org.eugene.ui.Main;
import org.eugene.ui.Table;

import javafx.concurrent.Task;
import javafx.stage.FileChooser;
import org.eugene.ui.FileProgress;
import javafx.stage.Stage;

public class Renderer {

    private static final String LAST_DIRECTORY = "lastOpenDirectory";
    private final Preferences preferences;
    private Stage stage;
    private TableRenderer tableRenderer;
    private DashboardRenderer dashboardRenderer;

    private List<String> showingList;
    private ViewerRows rows;

    public Renderer(Stage stage) {
        this(stage, Preferences.userNodeForPackage(Main.class));
    }

    Renderer(Stage stage, Preferences preferences) {
        this.preferences = preferences;
        this.stage = stage;
        tableRenderer = new TableRenderer();
        dashboardRenderer = new DashboardRenderer();
    }

    public void initUI() {
        Table table = new Table(stage, this);
        Dashboard dashboard = new Dashboard(stage, table);
        tableRenderer.setTable(table);
        dashboardRenderer.setDashboard(dashboard);
        Main main = new Main(stage, table, dashboard);
        main.initUI(this);
    }

    private boolean load(Path path) {
        DataParser dataParser;
        if (path.toString().toLowerCase().endsWith("orc")) {
            dataParser = new ORCDataParser();
        } else if (path.toString().toLowerCase().endsWith("avro")) {
            dataParser = new AVRODataParser();
        } else if (usePaging(path, Config.getInstance().enableAnalytics())) {
            ParquetPages pages = FileProgress.run(stage, "Open Parquet", new Task<ParquetPages>() {
                @Override protected ParquetPages call() throws Exception {
                    return new ParquetPages(path);
                }
            });
            if (pages == null) return false;
            new ParquetDataParser().publishPages(path, pages);
            return display(path, ViewerRows.paged(pages));
        } else {
            dataParser = new ParquetDataParser();
        }
        if (!dataParser.parseData(path)) return false;
        return display(path, ViewerRows.loaded(path, VirtualDB.getInstance().getCommonData().getData()));
    }

    static boolean usePaging(Path path, boolean analytics) {
        var uri = path.toUri();
        return !analytics && uri.getAuthority() == null
                && (uri.getScheme() == null || "file".equalsIgnoreCase(uri.getScheme()));
    }

    private boolean display(Path path, ViewerRows source) {
        rows = source;
        CommonData data = VirtualDB.getInstance().getCommonData();
        showingList = new ArrayList<>(data.getColumnToType().keySet());
        dashboardRenderer.refreshMetaInfo(data.getSchema(), path.toString(), VirtualDB.getInstance().getTableMeta());
        refreshTable();
        return true;
    }

    public boolean loadAndShow(Map<String, String> map) {
        AWSS3Reader awss3Reader = new AWSS3Reader();
        Path path = awss3Reader.read(map.get(Constants.BUCKET), map.get(Constants.FILE), map.get(Constants.REGION),
                map.get(Constants.ACCESSKEY), map.get(Constants.SECRETKEY));
        return load(path);
    }

    public boolean loadAndShow(Path path) {
        return load(path);
    }

    public boolean loadAndShow() {
        File selected = chooseLocalFile(initialDirectory());
        if (selected == null) return false;

        String path = selected.getAbsolutePath();
        if (SystemUtils.IS_OS_WINDOWS) path = resolveShortPath(path);
        if (!loadAndShow(new Path(path))) return false;

        String parent = new File(path).getParent();
        if (parent != null && parent.length() <= Preferences.MAX_VALUE_LENGTH) {
            preferences.put(LAST_DIRECTORY, parent);
        }
        return true;
    }

    private File initialDirectory() {
        String path = preferences.get(LAST_DIRECTORY, "");
        if (path.isEmpty()) return null;
        File directory = new File(path);
        return directory.isAbsolute() && directory.isDirectory() && directory.canRead()
                && directory.canExecute() ? directory : null;
    }

    File chooseLocalFile(File initialDirectory) {
        FileChooser chooser = new FileChooser();
        if (initialDirectory != null) chooser.setInitialDirectory(initialDirectory);
        return chooser.showOpenDialog(stage);
    }

    String resolveShortPath(String input) {
        if (Paths.get(input).toAbsolutePath().toString().contains("~")) {
            java.nio.file.Path inputPath = Paths.get(input);
            String psDosToLongPathCmdFmt = "powershell \"(Get-Item -LiteralPath '"
                    + inputPath.toAbsolutePath().toString() + "').FullName\"";
            try {
                String output = "";
                int exitVal = 0;
                try {
                    Process proc = Runtime.getRuntime().exec(psDosToLongPathCmdFmt);
                    output = new BufferedReader(new InputStreamReader(proc.getInputStream())).lines()
                            .collect(Collectors.joining(System.lineSeparator()));
                    proc.waitFor();
                    exitVal = proc.exitValue();
                } catch (Exception e) {
                    e.printStackTrace();
                    output = input;
                }
                return output;
            } catch (Exception e) {
                return input;
            }
        }
        return input;
    }

    public ViewerRows rows() {
        return rows;
    }

    public List<String> columns() {
        return List.copyOf(VirtualDB.getInstance().getCommonData().getColumnToType().keySet());
    }

    public void refreshTable() {
        refreshTable(showingList);
    }

    public void refreshTable(List<String> showingList) {
        this.showingList = showingList;
        tableRenderer.refresh(showingList, columns(), rows);
    }

    public void refreshAggregationPane(String columnName) {
        if (!Config.getInstance().enableAnalytics()) {
            return;
        }
        CommonData commonData = VirtualDB.getInstance().getCommonData();
        List<String> typeList = new ArrayList<String>();
        typeList.add("INTEGER");
        typeList.add("INT");
        typeList.add("LONG");
        typeList.add("DOUBLE");
        typeList.add("FLOAT");
        typeList.add("UNION");
        if (!typeList.contains(commonData.getColumnToType().get(columnName).toUpperCase())) {
            return;
        }
        ;
        Map<String, String> keyToValue = PhysicalDB.getInstance().getAggregation(columnName);
        dashboardRenderer.refreshAggregationPane(columnName, keyToValue);
    }

    public void refreshProportionPane(String columnName) {
        if (!Config.getInstance().enableAnalytics()) {
            return;
        }
        CommonData commonData = VirtualDB.getInstance().getCommonData();
        List<String> typeList = new ArrayList<String>();
        typeList.add("INTEGER");
        typeList.add("INT");
        typeList.add("LONG");
        typeList.add("DOUBLE");
        typeList.add("FLOAT");
        typeList.add("UNION");
        if (typeList.contains(commonData.getColumnToType().get(columnName).toUpperCase())) {
            return;
        }
        Map<String, Integer> itemToCount = PhysicalDB.getInstance().getProportion(columnName);
        dashboardRenderer.refreshProportionPane(columnName, itemToCount);
    }

}
