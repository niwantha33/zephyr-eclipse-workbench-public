// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Explicit mapping from observed trace labels to design thread IDs. No guessed identities. */
public final class VisualRuntimeOverlay {
    private VisualRuntimeOverlay() { }
    public record Row(String name, long runningNs, BigDecimal percentage) {
        public Row {
            if (name == null || runningNs < 0 || percentage == null
                    || percentage.signum() < 0 || percentage.compareTo(BigDecimal.valueOf(100)) > 0)
                throw new IllegalArgumentException("Invalid observed CPU row.");
        }
    }
    /** Wall-clock marker interval, not exclusive CPU execution or a proven WCET. */
    public record CycleTiming(long elapsedNs, String budgetAssessment) { }
    public static CycleTiming cycleTiming(long startNs, long finishNs, long wcetUs) {
        if (startNs < 0 || finishNs < startNs || wcetUs < 0)
            throw new IllegalArgumentException("Invalid cycle timing.");
        long elapsed = finishNs - startNs;
        String assessment = wcetUs == 0 ? "WCET unspecified"
                : java.math.BigInteger.valueOf(elapsed).compareTo(
                        java.math.BigInteger.valueOf(wcetUs).multiply(java.math.BigInteger.valueOf(1000))) <= 0
                        ? "Elapsed within budget" : "Elapsed above budget; CPU WCET unknown";
        return new CycleTiming(elapsed, assessment);
    }
    public static List<String> eligibleNames(List<Row> rows) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Row row : rows) if (!row.name().isBlank())
            counts.merge(row.name(), 1, Integer::sum);
        return counts.entrySet().stream().filter(e -> e.getValue() == 1).map(Map.Entry::getKey).sorted().toList();
    }
    public static Map<UUID, Row> project(VisualSystemModel model, Map<UUID, String> mapping, List<Row> rows) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        mapping.values().forEach(name -> counts.merge(name, 1, Integer::sum));
        Map<String, Row> byName = new LinkedHashMap<>();
        for (Row row : rows) byName.put(row.name(), row);
        var eligible = new java.util.HashSet<>(eligibleNames(rows));
        Map<UUID, Row> projected = new LinkedHashMap<>();
        for (var n : model.nodes()) {
            if (n.kind() != VisualSystemModel.Kind.THREAD) continue;
            String name = mapping.get(n.id());
            if (name != null && eligible.contains(name) && counts.get(name) == 1)
                projected.put(n.id(), byName.get(name));
        }
        return Map.copyOf(projected);
    }
}
