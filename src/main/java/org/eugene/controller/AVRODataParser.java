package org.eugene.controller;


import org.apache.avro.Schema;
import org.apache.avro.generic.GenericRecord;
import org.apache.hadoop.fs.Path;
import org.eugene.core.avro.AVROReader;
import org.eugene.model.TableMeta;
import org.eugene.ui.Notifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AVRODataParser extends DataParser {

    @Override
    public boolean parseData(Path path) {
        super.parseData(path);
        AVROReader reader = new AVROReader();
        List<GenericRecord> originalData = reader.read(path);
        if(originalData == null)
        {
            return false;
        }
        if (originalData.isEmpty()) {
            Notifier.info("The file is empty");
            return false;
        }

        GenericRecord firstRecord = originalData.get(0);
        Schema schema = firstRecord.getSchema();

        int rowNumber = originalData.size();
        Map<String, String> columnToType = new LinkedHashMap<String, String>();

        for (Schema.Field field: schema.getFields())
        {
            Schema type = field.schema();
            if (type.getType() == Schema.Type.UNION) {
                var present = type.getTypes().stream().filter(t -> t.getType() != Schema.Type.NULL).toList();
                if (present.size() == 1) type = present.get(0);
            }
            columnToType.put(field.name(), type.getType().getName());
        }
        int columnNumber = columnToType.size();
        TableMeta tableMeta = new TableMeta();
        tableMeta.setRow(rowNumber);
        tableMeta.setColumn(columnNumber);

        List<List<String>> data = new ArrayList<>();
        for (int i = 0; i < originalData.size(); i++) {
            GenericRecord record = originalData.get(i);
            List<String> commonRecord = new ArrayList<>();
            for (int j = 0; j < columnNumber; j++) {
                if (record.get(j) == null){
                    commonRecord.add(null);
                }else{
                    commonRecord.add(String.valueOf(record.get(j)));
                }
            }
            data.add(commonRecord);
        }

        super.persistData(schema.toString(), columnToType, data, tableMeta, path);

        return true;
    }
}
