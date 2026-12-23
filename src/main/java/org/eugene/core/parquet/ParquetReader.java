package org.eugene.core.parquet;

import org.apache.hadoop.fs.Path;
import org.apache.parquet.column.page.PageReadStore;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.convert.GroupRecordConverter;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.eugene.model.ParquetLayout;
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
        return readWithFooter(path, consumer).schema();
    }

    public record Result(MessageType schema, ParquetLayout layout) {}

    public Result readWithFooter(Path path, Consumer<Group> consumer) throws IOException {
        var status = path.getFileSystem(getConfiguration()).getFileStatus(path);
        var input = HadoopInputFile.fromStatus(status, getConfiguration());
        try (ParquetFileReader file = ParquetFileReader.open(input)) {
            var footer = file.getFooter();
            MessageType schema = footer.getFileMetaData().getSchema();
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
            return new Result(schema, ParquetLayout.from(footer, FooterSource.of(status, getConfiguration())));
        }
    }
}
