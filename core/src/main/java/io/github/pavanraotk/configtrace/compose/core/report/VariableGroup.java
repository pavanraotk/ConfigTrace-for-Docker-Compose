package io.github.pavanraotk.configtrace.compose.core.report;

import io.github.pavanraotk.configtrace.compose.core.report.Matrix.Row;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix.Status;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Variables whose names start the same way, such as {@code DB_HOST} and {@code DB_PORT}. This only helps reading:
 * Compose has no such grouping, so it says nothing about how the variables relate.
 *
 * @param prefix the shared start of the names including its underscore, or null for a variable on its own
 */
public record VariableGroup(String prefix, List<Row> rows) {

    /** Groups rows by the text up to the first underscore, in order of first appearance. A prefix used once is no group. */
    public static List<VariableGroup> of(List<Row> rows) {
        Map<String, List<Row>> byPrefix = new LinkedHashMap<>();
        for (Row row : rows) {
            int underscore = row.name().indexOf('_');
            // A name without a prefix is its own key. It cannot equal a prefix, which always ends in an underscore.
            String key = underscore > 0 ? row.name().substring(0, underscore + 1) : row.name();
            byPrefix.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }
        return byPrefix.entrySet().stream()
                .map(e -> new VariableGroup(e.getValue().size() > 1 ? e.getKey() : null, List.copyOf(e.getValue())))
                .toList();
    }

    public String label() {
        return prefix + "*";
    }

    /**
     * Counts what the whole group contains, whatever is filtered out. A variable can be counted twice, such as
     * one that is different because a service lacks it. Masked and unverified variables are always mentioned,
     * so a group never looks better checked than it is.
     *
     * @param masked tells whether a row's values are hidden at the moment
     */
    public String summary(Predicate<Row> masked) {
        List<String> parts = new ArrayList<>();
        // First, so it is still read if the end is cut off in a narrow column.
        add(parts, status(Status.UNKNOWN, masked), "unknown");
        add(parts, status(Status.DIFFERENT, masked), "different");
        add(parts, count(Row::missingSomewhere), "missing");
        add(parts, status(Status.MASKED, masked), "masked");
        add(parts, count(row -> row.status() != Status.UNKNOWN && row.cells().stream()
                .anyMatch(cell -> cell.variable() != null && !cell.variable().verified())), "not verified");
        add(parts, status(Status.SAME, masked), "same");
        return String.join(" · ", parts);
    }

    private long status(Status status, Predicate<Row> masked) {
        return count(row -> row.status(masked.test(row)) == status);
    }

    private long count(Predicate<Row> condition) {
        return rows.stream().filter(condition).count();
    }

    private static void add(List<String> parts, long count, String label) {
        if (count > 0) {
            parts.add(count + " " + label);
        }
    }
}
