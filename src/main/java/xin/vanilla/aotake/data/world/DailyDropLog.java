package xin.vanilla.aotake.data.world;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import xin.vanilla.aotake.data.DropStatistics;
import xin.vanilla.banira.common.util.JsonUtils;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.function.Consumer;

/**
 * Keep the original daily JSON document. Only the closing delimiters are replaced on append.
 */
final class DailyDropLog {
    private DailyDropLog() {
    }

    private static Path journal(Path file) {
        return file.resolveSibling(file.getFileName() + ".pending");
    }

    static synchronized void read(Path file, Consumer<DropStatistics> sink) throws IOException {
        replay(file);
        if (!Files.exists(file)) return;
        try (JsonReader in = new JsonReader(Files.newBufferedReader(file, StandardCharsets.UTF_8))) {
            in.beginObject();
            while (in.hasNext()) {
                if (!"entries".equals(in.nextName())) {
                    in.skipValue();
                    continue;
                }
                in.beginArray();
                while (in.hasNext()) {
                    if (in.peek() == JsonToken.BEGIN_OBJECT) {
                        sink.accept(DropStatistics.fromJson(JsonUtils.GSON.fromJson(in, com.google.gson.JsonObject.class)));
                    } else in.skipValue();
                }
                in.endArray();
            }
            in.endObject();
        }
    }

    static synchronized void write(Path file, String date, Iterable<DropStatistics> rows, boolean append) throws IOException {
        Files.createDirectories(file.getParent());
        replay(file);
        boolean extend = append && Files.exists(file) && Files.size(file) != 0;
        Path tmp = Files.createTempFile(file.getParent(), "stats-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)));
                 Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
                boolean comma = false;
                if (extend) {
                    try (RandomAccessFile previous = new RandomAccessFile(file.toFile(), "r")) {
                        previous.seek(previous.length());
                        if (back(previous) != '}' || back(previous) != ']')
                            throw new IOException("Invalid statistics trailer");
                        out.writeLong(previous.getFilePointer());
                        int last = back(previous);
                        if (last != '}' && last != '[') throw new IOException("Invalid statistics entry");
                        comma = last == '}';
                    }
                } else {
                    writer.write("{\"date\":");
                    JsonUtils.GSON.toJson(date, writer);
                    writer.write(",\"entries\":[");
                }
                for (DropStatistics row : rows) {
                    if (comma) writer.write(',');
                    JsonUtils.GSON.toJson(row.toJson(), writer);
                    comma = true;
                }
                writer.write("]}\n");
            }
            Path target = extend ? journal(file) : file;
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static int back(RandomAccessFile file) throws IOException {
        while (file.getFilePointer() > 0) {
            long pos = file.getFilePointer() - 1;
            file.seek(pos);
            int c = file.read();
            file.seek(pos);
            if (c > ' ') return c;
        }
        throw new IOException("Incomplete statistics file");
    }

    // A committed batch is replayable at the same offset even after a partial write or a failed delete.
    static synchronized void replay(Path file) throws IOException {
        Path pending = journal(file);
        if (!Files.exists(pending)) return;
        if (!Files.isRegularFile(file)) throw new IOException("Missing statistics file for " + pending);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(pending)));
             RandomAccessFile output = new RandomAccessFile(file.toFile(), "rw")) {
            long offset = in.readLong();
            long size = Files.size(pending) - Long.BYTES;
            if (offset <= 0 || offset > output.length() || size < 3 || output.length() - offset > size + 4096) {
                throw new IOException("Invalid statistics journal for " + file);
            }
            output.seek(offset);
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) != -1) output.write(buffer, 0, n);
            output.setLength(output.getFilePointer());
            output.getFD().sync();
        }
        Files.delete(pending);
    }
}
