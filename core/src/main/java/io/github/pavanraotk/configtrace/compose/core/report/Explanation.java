package io.github.pavanraotk.configtrace.compose.core.report;

import io.github.pavanraotk.configtrace.compose.core.masking.SensitiveNames;
import io.github.pavanraotk.configtrace.compose.core.model.Declaration;
import io.github.pavanraotk.configtrace.compose.core.model.InterpolatedField;
import io.github.pavanraotk.configtrace.compose.core.model.Reference;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import java.util.ArrayList;
import java.util.List;

/** Explains one cell of the matrix as lines of text, each with a place to navigate to. */
public final class Explanation {

    /** @param location source to open, or null */
    public record Line(String text, SourceLocation location) {
        /** Omits the text, which may contain a revealed value. */
        @Override
        public String toString() {
            return "Line " + location;
        }
    }

    private Explanation() {}

    public static List<Line> of(Matrix.Row row, Matrix.Cell cell, boolean reveal) {
        boolean masked = row.sensitive() && !reveal;
        List<Line> lines = new ArrayList<>();
        ResolvedVariable variable = cell.variable();
        lines.add(new Line(row.name() + " → " + cell.service().name() + ": " + cell.text(masked), null));
        if (variable == null) {
            lines.add(new Line(cell.unknown()
                    ? "No declaration found, but part of this service could not be analysed"
                    : "Not declared for this service", null));
            return lines;
        }
        lines.add(new Line(variable.verified()
                ? "Value verified by Docker Compose. Sources are ConfigTrace's own analysis" : "Not verified by Docker Compose", null));
        if (variable.winner() == null) {
            lines.add(new Line("Reported by Docker Compose, but no declaration was found", null));
            return lines;
        }
        describe(variable.winner(), "Winner", masked, lines);
        variable.overridden().forEach(d -> describe(d, "Overridden", masked, lines));
        for (InterpolatedField field : cell.service().fields()) {
            if (field.references().stream().anyMatch(r -> r.name().equals(row.name()) && notFound(r))) {
                lines.add(new Line(field.location() + "  " + field.yamlPath() + " refers to " + row.name()
                        + " but cannot see this value: container variables are not available to Compose YAML",
                        field.location()));
            }
        }
        return lines;
    }

    private static void describe(Declaration declaration, String role, boolean masked, List<Line> lines) {
        String value = switch (declaration.state()) {
            case UNSET -> "no value";
            case UNKNOWN -> "unknown value";
            case EMPTY -> masked ? SensitiveNames.MASK : "\"\"";
            case VALUE -> masked ? SensitiveNames.MASK : declaration.value();
        };
        String layer = declaration.layer() == Declaration.Layer.ENVIRONMENT ? "environment" : "env_file";
        lines.add(new Line(role + ": " + declaration.location() + "  " + layer + ": " + value, declaration.location()));
        for (Reference reference : declaration.references().stream().distinct().toList()) {
            lines.add(new Line("    " + describe(reference), reference.source()));
        }
    }

    private static String describe(Reference reference) {
        String name = reference.name();
        return switch (reference.outcome()) {
            case RESOLVED -> name + " comes from "
                    + (reference.source() == null ? "the process environment" : reference.source());
            case DEFAULTED -> name + " is not set, so the default is used";
            case ALTERNATE -> name + " selects whether the alternate value is used";
            case MISSING -> name + " is not set, so it becomes an empty string";
            case REQUIRED_MISSING -> name + " is required but not set";
        };
    }

    private static boolean notFound(Reference reference) {
        return switch (reference.outcome()) {
            case DEFAULTED, MISSING, REQUIRED_MISSING -> true;
            case RESOLVED, ALTERNATE -> false;
        };
    }
}
