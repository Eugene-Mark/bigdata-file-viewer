package org.eugene.model;

import org.apache.parquet.hadoop.metadata.FileMetaData.EncryptionType;
import org.apache.parquet.hadoop.metadata.ParquetMetadata;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** A bounded preview. Do not retain the footer or column statistics after reading. */
public record ParquetLayout(int groupCount, long rows, int columns, String codecs,
                            String writer, int metadataEntries, String magic, List<RowGroup> preview) {
    public record RowGroup(int number, long firstRow, long rows, long compressedBytes) {}

    public static ParquetLayout from(ParquetMetadata footer) {
        var blocks = footer.getBlocks();
        var file = footer.getFileMetaData();
        var preview = new ArrayList<RowGroup>();
        var codecs = new TreeSet<String>();
        long rows = 0;
        for (int i = 0; i < blocks.size(); i++) {
            var block = blocks.get(i);
            for (var column : block.getColumns()) codecs.add(column.getCodec().name());
            if (blocks.size() <= 5 || i < 2 || i >= blocks.size() - 2) {
                preview.add(new RowGroup(i + 1, rows + 1, block.getRowCount(), block.getCompressedSize()));
            }
            rows += block.getRowCount();
        }
        return new ParquetLayout(blocks.size(), rows, file.getSchema().getColumns().size(),
                String.join(", ", codecs), file.getCreatedBy(), file.getKeyValueMetaData().size(),
                file.getEncryptionType() == EncryptionType.ENCRYPTED_FOOTER ? "PARE" : "PAR1",
                List.copyOf(preview));
    }
}
