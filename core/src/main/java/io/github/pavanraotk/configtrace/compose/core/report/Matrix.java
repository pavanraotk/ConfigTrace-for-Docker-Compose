package io.github.pavanraotk.configtrace.compose.core.report;

import io.github.pavanraotk.configtrace.compose.core.masking.SensitiveNames;
import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.ServiceEnvironment;
import io.github.pavanraotk.configtrace.compose.core.model.ValueState;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** The service comparison: one row per variable and one cell per service. Shared by the table and exports. */
public record Matrix(List<String> services, List<Row> rows) {

    public enum Status {
        SAME("Same"),
        DIFFERENT("Different"),
        /** Declared somewhere without a value. */
        MISSING("Missing"),
        MASKED("Masked"),
        UNKNOWN("Unknown");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** @param sensitive true if any cell is sensitive, so a value cannot leak through another service */
    public record Row(String name, boolean sensitive, List<Cell> cells, Status status) {

        /** Returns the status to show. Pass {@code masked} as false only for an explicit reveal in the IDE. */
        public Status status(boolean masked) {
            return masked ? status : Matrix.status(cells, false);
        }

        /** Returns true if any service lacks a value, whether it is unset or not declared at all. */
        public boolean missingSomewhere() {
            return cells.stream().anyMatch(Cell::missing);
        }
    }

    /** @param variable null if the service does not declare the variable */
    public record Cell(ServiceEnvironment service, ResolvedVariable variable) {

        public boolean unknown() {
            return variable == null ? !service.complete() : variable.state() == ValueState.UNKNOWN;
        }

        /** Returns true if the service is known to get no value: "Unset" or "Absent". */
        public boolean missing() {
            return !unknown() && (variable == null || variable.state() == ValueState.UNSET);
        }

        /** Returns the text to show. Pass {@code masked} as false only for an explicit reveal in the IDE. */
        public String text(boolean masked) {
            if (unknown()) {
                return "Unknown";
            }
            if (variable == null) {
                return "Absent";
            }
            return switch (variable.state()) {
                case UNSET -> "Unset";
                case EMPTY -> masked ? SensitiveNames.MASK : "\"\"";
                default -> masked ? SensitiveNames.MASK : variable.value();
            };
        }
    }

    public static Matrix of(Analysis analysis) {
        List<ServiceEnvironment> services = List.copyOf(analysis.services().values());
        Set<String> names = new TreeSet<>();
        services.forEach(s -> names.addAll(s.variables().keySet()));
        List<Row> rows = new ArrayList<>();
        for (String name : names) {
            List<Cell> cells = services.stream().map(s -> new Cell(s, s.variables().get(name))).toList();
            boolean sensitive = cells.stream().anyMatch(c -> c.variable() != null && SensitiveNames.isSensitive(c.variable()));
            rows.add(new Row(name, sensitive, cells, status(cells, sensitive)));
        }
        return new Matrix(services.stream().map(ServiceEnvironment::name).toList(), rows);
    }

    private static Status status(List<Cell> cells, boolean sensitive) {
        if (cells.stream().anyMatch(Cell::unknown)) {
            return Status.UNKNOWN;
        }
        if (cells.stream().anyMatch(c -> c.variable() != null && c.variable().state() == ValueState.UNSET)) {
            return Status.MISSING;
        }
        if (sensitive) {
            return Status.MASKED;
        }
        Set<String> distinct = new HashSet<>();
        // A null marks an absent variable, so it differs from the text "Absent".
        cells.forEach(c -> distinct.add(c.variable() == null ? null : c.variable().value()));
        return distinct.size() == 1 ? Status.SAME : Status.DIFFERENT;
    }
}
