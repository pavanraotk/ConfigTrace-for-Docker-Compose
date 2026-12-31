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

/** Renders the service comparison as Markdown. Sensitive values are always masked. */
public final class MatrixReport {

    private MatrixReport() {}

    public static String markdown(Analysis analysis) {
        List<ServiceEnvironment> services = List.copyOf(analysis.services().values());
        Set<String> names = new TreeSet<>();
        services.forEach(s -> names.addAll(s.variables().keySet()));

        List<String> header = new ArrayList<>(List.of("Variable"));
        services.forEach(s -> header.add(s.name()));
        header.add("Status");
        StringBuilder out = new StringBuilder();
        row(out, header);
        row(out, header.stream().map(h -> "---").toList());
        for (String name : names) {
            // One sensitive cell masks the row, so a value cannot leak through another service.
            boolean sensitive = services.stream().map(s -> s.variables().get(name))
                    .anyMatch(v -> v != null && SensitiveNames.isSensitive(v));
            List<String> cells = new ArrayList<>(List.of(name));
            services.forEach(s -> cells.add(cell(s, name, sensitive)));
            cells.add(status(services, name, sensitive));
            row(out, cells);
        }
        return out.toString();
    }

    public static String cell(ServiceEnvironment service, String name, boolean sensitive) {
        ResolvedVariable variable = service.variables().get(name);
        if (variable == null) {
            return service.complete() ? "Absent" : "Unknown";
        }
        return switch (variable.state()) {
            case UNKNOWN -> "Unknown";
            case UNSET -> "Unset";
            case EMPTY -> sensitive ? SensitiveNames.MASK : "\"\"";
            case VALUE -> sensitive ? SensitiveNames.MASK : variable.value();
        };
    }

    private static String status(List<ServiceEnvironment> services, String name, boolean sensitive) {
        Set<String> distinct = new HashSet<>();
        boolean unset = false;
        for (ServiceEnvironment service : services) {
            String cell = cell(service, name, false);
            ResolvedVariable variable = service.variables().get(name);
            if (variable == null ? !service.complete() : variable.state() == ValueState.UNKNOWN) {
                return "Unknown";
            }
            unset |= variable != null && variable.state() == ValueState.UNSET;
            // Prefix with the state, so the text "Absent" is not confused with an absent variable.
            distinct.add((variable == null ? "ABSENT" : variable.state()) + ":" + cell);
        }
        if (unset) {
            return "Missing";
        }
        return sensitive ? "Masked" : distinct.size() == 1 ? "Same" : "Different";
    }

    private static void row(StringBuilder out, List<String> cells) {
        out.append('|');
        cells.forEach(c -> out.append(' ')
                .append(c.replace("\\", "\\\\").replace("|", "\\|").replaceAll("\\R", " ")).append(" |"));
        out.append('\n');
    }
}
