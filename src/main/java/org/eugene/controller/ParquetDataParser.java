package org.eugene.controller;

import org.apache.hadoop.fs.Path;
import org.apache.parquet.hadoop.metadata.ParquetMetadata;
import org.eugene.model.ParquetLayout;
import org.eugene.core.parquet.ParquetReader;
import org.eugene.model.TableMeta;
import org.eugene.ui.Notifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ParquetDataParser extends DataParser {
    @Override
    public boolean parseData(Path path) {
        super.parseData(path);
        List<List<String>> data = new ArrayList<>();
        ParquetMetadata footer;
        try {
            footer = new ParquetReader().readWithFooter(path, row -> data.add(ParquetDisplay.row(row)));
        } catch (Exception e) {
            Notifier.errorWithException(e);
            return false;
        }
        if (data.isEmpty()) {
            Notifier.info("The file is empty");
            return false;
        }

        var schema = footer.getFileMetaData().getSchema();
        Map<String, String> columnToType = new LinkedHashMap<>();
        schema.getFields().forEach(field -> columnToType.put(field.getName(), ParquetDisplay.columnType(field)));
        TableMeta tableMeta = new TableMeta();
        tableMeta.setParquetLayout(ParquetLayout.from(footer));
        tableMeta.setRow(data.size());
        tableMeta.setColumn(schema.getFieldCount());
        persistData(ParquetDisplay.schemaJson(schema), columnToType, data, tableMeta, path);
        return true;
    }
}
