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
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;

/** Bounded original integer-model interchange and portable C99 backend. No code is loaded. */
public final class AiIntegerModel {
    public static final int MAX_BYTES = 32768;
    private final int inputs, hidden, outputs;
    private final int[] w1, b1, w2, b2;
    private final String[] labels;
    private final String sha256;

    public record Result(int index, String label, int[] scores) {
        public Result { scores = scores.clone(); }
        @Override public int[] scores() { return scores.clone(); }
    }

    private AiIntegerModel(int[] shape, int[] w1, int[] b1, int[] w2,
                           int[] b2, String[] labels, String sha256) {
        this.inputs = shape[0];
        this.hidden = shape[1];
        this.outputs = shape[2];
        this.w1 = w1; this.b1 = b1; this.w2 = w2; this.b2 = b2;
        this.labels = labels;
        this.sha256 = sha256;
    }

    public int inputs() { return inputs; }
    public int hidden() { return hidden; }
    public int outputs() { return outputs; }
    public int parameterBytes() { return w1.length + w2.length + 4 * (b1.length + b2.length); }
    public int macTerms() { return w1.length + w2.length; }
    public String sha256() { return sha256; }
    public String[] labels() { return labels.clone(); }

    public static AiIntegerModel load(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Select a regular model file.");
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            return parse(stream.readNBytes(MAX_BYTES + 1));
        }
    }

    public static AiIntegerModel parse(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES)
            throw new IllegalArgumentException("Model is empty or exceeds 32 KiB.");
        byte[] snapshot = bytes.clone();
        String source = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(snapshot)).toString();
        String[] lines = source.replace("\r\n", "\n").split("\n", -1);
        if (lines.length == 8 && lines[7].isEmpty()) lines = Arrays.copyOf(lines, 7);
        if (lines.length != 7 || !lines[0].equals("ZEW-AI-1"))
            throw new IllegalArgumentException("Expected exactly seven ZEW-AI-1 model lines.");
        int[] shape = ints(field(lines[1], "shape"), 3, 1, 32);
        if (shape[0] > 16 || shape[2] < 2 || shape[2] > 8)
            throw new IllegalArgumentException("Shape limits: 1–16 inputs, 1–32 hidden, 2–8 outputs.");
        String[] labels = field(lines[2], "labels").split(",", -1);
        if (labels.length != shape[2]) throw new IllegalArgumentException("Label count differs from output shape.");
        var unique = new HashSet<String>();
        for (String label : labels)
            if (!label.matches("[A-Za-z][A-Za-z0-9_-]{0,31}") || !unique.add(label))
                throw new IllegalArgumentException("Labels must be unique simple identifiers.");
        return new AiIntegerModel(shape,
                ints(field(lines[3], "w1"), shape[0] * shape[1], -128, 127),
                ints(field(lines[4], "b1"), shape[1], -1000000, 1000000),
                ints(field(lines[5], "w2"), shape[1] * shape[2], -128, 127),
                ints(field(lines[6], "b2"), shape[2], -1000000, 1000000), labels, digest(snapshot));
    }

    private static String digest(byte[] data) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data)); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static String field(String line, String key) {
        if (!line.startsWith(key + "=")) throw new IllegalArgumentException("Expected " + key + " field.");
        return line.substring(key.length() + 1);
    }

    private static int[] ints(String text, int count, int min, int max) {
        String[] fields = text.split(",", -1);
        if (fields.length != count) throw new IllegalArgumentException("Integer count must equal " + count + ".");
        int[] result = new int[count];
        for (int i = 0; i < count; i++) {
            if (!fields[i].matches("-?(?:0|[1-9][0-9]{0,6})"))
                throw new IllegalArgumentException("Expected bounded decimal integers.");
            int n = Integer.parseInt(fields[i]);
            if (n < min || n > max) throw new IllegalArgumentException("Integer out of range: " + min + ".." + max);
            result[i] = n;
        }
        return result;
    }

    public Result infer(String text) {
        return infer(ints(text, inputs, 0, 127));
    }

    public Result infer(int[] input) {
        if (input == null || input.length != inputs) throw new IllegalArgumentException("Incorrect input count.");
        int[] x = input.clone();
        for (int n : x) if (n < 0 || n > 127) throw new IllegalArgumentException("Inputs must be 0..127.");
        int[] h = new int[hidden];
        for (int i = 0; i < hidden; i++) {
            int acc = b1[i];
            for (int j = 0; j < inputs; j++) acc += w1[i * inputs + j] * x[j];
            h[i] = Math.min(127, Math.max(0, acc)) / 8;
        }
        int[] scores = new int[outputs];
        int best = 0;
        for (int i = 0; i < outputs; i++) {
            int acc = b2[i];
            for (int j = 0; j < hidden; j++) acc += w2[i * hidden + j] * h[j];
            scores[i] = acc;
            if (scores[i] > scores[best]) best = i;
        }
        return new Result(best, labels[best], scores);
    }

    /** Export a self-contained, compile-time shaped C backend; no imported strings become C code. */
    public String header() {
        StringBuilder out = new StringBuilder();
        out.append("/* Generated by Zephyr Embedded AI Studio; source model SHA-256: ")
                .append(sha256).append("\n * Imported model rights remain with their respective holders.\n")
                .append(" * Runtime implementation: Apache-2.0. No licence approval implied. */\n")
                .append("#ifndef ZEW_AI_IMPORTED_MODEL_H\n#define ZEW_AI_IMPORTED_MODEL_H\n")
                .append("#include <stdint.h>\n#include <stddef.h>\n")
                .append("enum { ZEW_AI_INPUTS = ").append(inputs)
                .append(", ZEW_AI_HIDDEN = ").append(hidden)
                .append(", ZEW_AI_OUTPUTS = ").append(outputs).append(" };\n");
        array(out, "int8_t", "zew_ai_w1", w1);
        array(out, "int32_t", "zew_ai_b1", b1);
        array(out, "int8_t", "zew_ai_w2", w2);
        array(out, "int32_t", "zew_ai_b2", b2);
        out.append("static inline const char *zew_ai_label(int index) {\n")
                .append("    switch (index) {\n");
        for (int i = 0; i < labels.length; i++)
            out.append("    case ").append(i).append(": return \"").append(labels[i]).append("\";\n");
        out.append("    default: return \"invalid\";\n    }\n}\n");
        out.append("""
                /* Correctly sized buffers required. Invalid input leaves output unchanged. */
                static inline int zew_ai_infer(const uint8_t input[ZEW_AI_INPUTS],
                                               int32_t scores[ZEW_AI_OUTPUTS])
                {
                    uint8_t h[ZEW_AI_HIDDEN];
                    int32_t logits[ZEW_AI_OUTPUTS];
                    int best = 0;
                    if (input == NULL || scores == NULL) return -1;
                    for (size_t j = 0; j < ZEW_AI_INPUTS; ++j)
                        if (input[j] > 127U) return -1;
                    for (size_t i = 0; i < ZEW_AI_HIDDEN; ++i) {
                        int32_t acc = zew_ai_b1[i];
                        for (size_t j = 0; j < ZEW_AI_INPUTS; ++j)
                            acc += (int32_t)zew_ai_w1[i * ZEW_AI_INPUTS + j] * input[j];
                        if (acc < 0) acc = 0;
                        if (acc > 127) acc = 127;
                        h[i] = (uint8_t)(acc / 8);
                    }
                    for (size_t i = 0; i < ZEW_AI_OUTPUTS; ++i) {
                        int32_t acc = zew_ai_b2[i];
                        for (size_t j = 0; j < ZEW_AI_HIDDEN; ++j)
                            acc += (int32_t)zew_ai_w2[i * ZEW_AI_HIDDEN + j] * h[j];
                        logits[i] = acc;
                        if (logits[i] > logits[best]) best = (int)i;
                    }
                    for (size_t i = 0; i < ZEW_AI_OUTPUTS; ++i) scores[i] = logits[i];
                    return best;
                }
                #endif
                """);
        return out.toString();
    }

    private static void array(StringBuilder out, String type, String name, int[] values) {
        out.append("static const ").append(type).append(' ').append(name).append('[')
                .append(values.length).append("] = {");
        for (int i = 0; i < values.length; i++) {
            if (i != 0) out.append(", ");
            out.append(values[i]);
        }
        out.append("};\n");
    }

    public void exportHeader(Path destination) throws IOException {
        Files.writeString(destination, header(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }
}
