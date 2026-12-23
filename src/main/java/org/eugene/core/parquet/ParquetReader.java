package org.eugene.core.parquet;

import org.apache.hadoop.fs.Path;
import org.apache.parquet.column.page.PageReadStore;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.convert.GroupRecordConverter;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.util.HadoopInputFile;
import org.apache.parquet.io.ColumnIOFactory;
import org.apache.parquet.io.MessageColumnIO;
import org.apache.parquet.io.RecordReader;
import org.apache.parquet.schema.MessageType;
import org.eugene.core.common.Reader;

import java.io.IOException;
import java.util.function.Consumer;

public class ParquetReader extends Reader {
    /** Deliver records in file order without retaining a second copy of the table. */
    public MessageType read(Path path, Consumer<Group> consumer) throws IOException {
        var input = HadoopInputFile.fromPath(path, getConfiguration());
        try (ParquetFileReader file = ParquetFileReader.open(input)) {
            MessageType schema = file.getFooter().getFileMetaData().getSchema();
            MessageColumnIO columns = new ColumnIOFactory().getColumnIO(schema);
            PageReadStore pages;
            while ((pages = file.readNextRowGroup()) != null) {
                try (PageReadStore batch = pages) {
                    RecordReader<Group> records = columns.getRecordReader(batch, new GroupRecordConverter(schema));
                    for (long i = 0; i < batch.getRowCount(); i++) {
                        consumer.accept(records.read());
                    }
                }
            }
            return schema;
        }
    }
}
