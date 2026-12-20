// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Strict numeric feature CSV. Session assignment is explicit, not a random row split. */
public final class AiDataset {
    public static final int MAX_ROWS = 2048, MAX_BYTES = 1024 * 1024;
    public record Sample(String session, String split, long timeUs, String label, int[] features) {
        public Sample { features = features.clone(); }
        @Override public int[] features() { return features.clone(); }
    }
    private final int inputs;
    private final List<Sample> rows;
    private final String sha256;
    private AiDataset(int inputs, List<Sample> rows, String sha256) {
        this.inputs = inputs; this.rows = List.copyOf(rows); this.sha256 = sha256;
    }
    public int inputs() { return inputs; }
    public List<Sample> rows() { return rows; }
    public String sha256() { return sha256; }
    public List<String> labels() {
        return List.copyOf(new TreeSet<>(rows.stream().map(Sample::label).toList()));
    }
    public static boolean identifier(String text) {
        return text != null && text.matches("[A-Za-z][A-Za-z0-9_-]{0,31}");
    }
    public static int[] features(String text, int count) {
        String[] fields = text.split(",", -1);
        if (fields.length != count || count < 1 || count > 16)
            throw new IllegalArgumentException("Feature count differs from schema.");
        int[] result = new int[count];
        for (int i = 0; i < count; i++) {
            if (!fields[i].matches("0|[1-9][0-9]{0,2}"))
                throw new IllegalArgumentException("Expected integer features in 0..127.");
            result[i] = Integer.parseInt(fields[i]);
            if (result[i] > 127) throw new IllegalArgumentException("Feature exceeds 127.");
        }
        return result;
    }
    public static AiDataset load(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Select a regular dataset.");
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            return parse(stream.readNBytes(MAX_BYTES + 1));
        }
    }
    public static AiDataset parse(byte[] raw) throws IOException {
        if (raw == null || raw.length == 0 || raw.length > MAX_BYTES)
            throw new IllegalArgumentException("Dataset exceeds byte bound or is empty.");
        byte[] bytes = raw.clone();
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        int end = lines.length - (lines[lines.length - 1].isEmpty() ? 1 : 0);
        String[] columns = lines[0].split(",", -1);
        int n = columns.length - 4;
        if (n < 1 || n > 16 || !lines[0].equals(header(n)) || end < 2 || end > MAX_ROWS + 1)
            throw new IllegalArgumentException("Invalid dataset schema or row limit.");
        Map<String, String> splits = new HashMap<>();
        Map<String, Long> times = new HashMap<>();
        List<Sample> result = new ArrayList<>();
        var labels = new TreeSet<String>();
        for (int i = 1; i < end; i++) {
            String[] f = lines[i].split(",", 5);
            if (f.length != 5 || !identifier(f[0]) || !identifier(f[3])
                    || !List.of("train", "validation").contains(f[1])
                    || !f[2].matches("0|[1-9][0-9]{0,17}"))
                throw new IllegalArgumentException("Invalid session, split, timestamp or label at row " + i);
            labels.add(f[3]);
            if (labels.size() > 8) throw new IllegalArgumentException("Dataset supports at most eight labels.");
            long time = Long.parseLong(f[2]);
            String split = splits.putIfAbsent(f[0], f[1]);
            Long last = times.put(f[0], time);
            if ((split != null && !split.equals(f[1])) || (last != null && time <= last))
                throw new IllegalArgumentException("Session crosses splits or timestamps are not increasing.");
            result.add(new Sample(f[0], f[1], time, f[3], features(f[4], n)));
        }
        try {
            return new AiDataset(n, result, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    public static String header(int n) {
        if (n < 1 || n > 16) throw new IllegalArgumentException("Feature count must be 1..16.");
        StringBuilder result = new StringBuilder("session,split,timestamp_us,label");
        for (int i = 0; i < n; i++) result.append(",f").append(i);
        return result.toString();
    }
    public static String csv(int[] values) {
        return Arrays.stream(values).mapToObj(Integer::toString).collect(java.util.stream.Collectors.joining(","));
    }
    public String text() {
        StringBuilder out = new StringBuilder(header(inputs)).append('\n');
        for (Sample row : rows) out.append(row.session()).append(',').append(row.split()).append(',')
                .append(row.timeUs()).append(',').append(row.label()).append(',')
                .append(csv(row.features())).append('\n');
        return out.toString();
    }
    public AiDataset merge(AiDataset other) throws IOException {
        if (other.inputs != inputs || rows.size() + other.rows.size() > MAX_ROWS)
            throw new IllegalArgumentException("Datasets differ in shape or exceed row bound.");
        var sessions = new java.util.HashSet<>(rows.stream().map(Sample::session).toList());
        if (other.rows.stream().anyMatch(row -> sessions.contains(row.session())))
            throw new IllegalArgumentException("Merge requires distinct session identifiers.");
        String second = other.text();
        return parse((text() + second.substring(second.indexOf('\n') + 1)).getBytes(StandardCharsets.UTF_8));
    }
    public void save(Path path) throws IOException {
        Files.writeString(path, text(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }
    public record Replay(int total, int correct, List<String> labels, List<List<Integer>> confusion) {}
    public Replay replay(AiIntegerModel model, String split) {
        List<String> labels = List.of(model.labels());
        if (model.inputs() != inputs || !labels.containsAll(labels()))
            throw new IllegalArgumentException("Model and dataset shape/labels differ.");
        if (!List.of("all", "train", "validation").contains(split))
            throw new IllegalArgumentException("Unknown replay split.");
        int[][] matrix = new int[labels.size()][labels.size()];
        int total = 0, correct = 0;
        for (Sample row : rows) {
            if (!split.equals("all") && !split.equals(row.split())) continue;
            int expected = labels.indexOf(row.label());
            int predicted = model.infer(row.features()).index();
            matrix[expected][predicted]++;
            total++;
            if (expected == predicted) correct++;
        }
        if (total == 0) throw new IllegalArgumentException("No rows for selected split.");
        return new Replay(total, correct, labels,
                Arrays.stream(matrix).map(a -> Arrays.stream(a).boxed().toList()).toList());
    }
}
