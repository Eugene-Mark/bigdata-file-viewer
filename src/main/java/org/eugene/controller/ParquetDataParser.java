package org.eugene.controller;

import org.apache.parquet.schema.MessageType;
import org.eugene.model.ParquetLayout;
import org.apache.hadoop.fs.Path;
import org.eugene.core.parquet.ParquetReader;
import org.eugene.model.TableMeta;
import org.eugene.ui.Notifier;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class ParquetDataParser extends DataParser {
    /** Stream table-ready rows without initializing the UI or updating viewer state. */
    public static ParquetReader.Result readRows(Path path, Consumer<List<String>> consumer) throws IOException {
        return new ParquetReader().readWithFooter(path, row -> consumer.accept(ParquetDisplay.row(row)));
    }

    @Override
    public boolean parseData(Path path) {
        super.parseData(path);
        List<List<String>> data = new ArrayList<>();
        ParquetReader.Result result;
        try {
            result = readRows(path, data::add);
        } catch (Exception e) {
            Notifier.errorWithException(e);
            return false;
        }
        if (data.isEmpty()) {
            Notifier.info("The file is empty");
            return false;
        }

        publish(path, result, data);
        return true;
    }

    void publishPages(Path path, ParquetPages pages) {
        super.parseData(path);
        publish(path, new ParquetReader.Result(pages.schema(), pages.layout()), List.of());
    }

    void publishDataset(Path path, ParquetDataset dataset) {
        super.parseData(path);
        publish(path, dataset.schema(), null, dataset.size(), List.of());
    }

    private void publish(Path path, ParquetReader.Result result, List<List<String>> data) {
        publish(path, result.schema(), result.layout(), result.layout().rows(), data);
    }

    private void publish(Path path, MessageType schema, ParquetLayout layout,
                         long rows, List<List<String>> data) {
        Map<String, String> columnToType = new LinkedHashMap<>();
        schema.getFields().forEach(field -> columnToType.put(field.getName(), ParquetDisplay.columnType(field)));
        TableMeta tableMeta = new TableMeta();
        tableMeta.setParquetLayout(layout);
        tableMeta.setRow(rows);
        tableMeta.setColumn(schema.getFieldCount());
        persistData(ParquetDisplay.schemaJson(schema), columnToType, data, tableMeta, path);
    }
}
