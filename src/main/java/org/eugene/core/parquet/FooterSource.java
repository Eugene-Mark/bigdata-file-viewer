package org.eugene.core.parquet;

import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.FileStatus;
import org.apache.hadoop.fs.Path;
import org.apache.parquet.format.FileMetaData;
import org.apache.parquet.format.Util;
import org.apache.parquet.hadoop.util.HadoopInputFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Reopen only on inspection. The normalized Hadoop metadata loses optional Thrift fields. */
public record FooterSource(Path path, Configuration configuration, long length, long modified) {
    public record Footer(FileMetaData metadata, int bytes) {}

    public static FooterSource of(FileStatus status, Configuration configuration) {
        return new FooterSource(status.getPath(), configuration, status.getLen(), status.getModificationTime());
    }

    public Footer read() throws IOException {
        var status = path.getFileSystem(configuration).getFileStatus(path);
        if (status.getLen() != length || status.getModificationTime() != modified) {
            throw new IOException("File changed. Reopen it to inspect the new footer.");
        }
        try (var stream = HadoopInputFile.fromStatus(status, configuration).newStream()) {
            if (length < 12) throw new IOException("Incomplete Parquet file");
            stream.seek(length - 8);
            byte[] trailer = new byte[8];
            stream.readFully(trailer);
            String magic = new String(trailer, 4, 4, StandardCharsets.US_ASCII);
            if ("PARE".equals(magic)) throw new IOException("Encrypted footer details unavailable");
            if (!"PAR1".equals(magic)) throw new IOException("Invalid Parquet trailer");
            int bytes = ByteBuffer.wrap(trailer).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (bytes <= 0 || bytes > length - 12) throw new IOException("Invalid footer length");
            stream.seek(length - 8 - bytes);
            return new Footer(Util.readFileMetaData(stream), bytes);
        }
    }
}
