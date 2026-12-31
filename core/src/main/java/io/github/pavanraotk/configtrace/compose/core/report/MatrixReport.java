package io.github.pavanraotk.configtrace.compose.core.report;

import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import java.util.ArrayList;
import java.util.List;

/** Renders comparison rows as Markdown. Sensitive values are always masked, whatever the IDE is revealing. */
public final class MatrixReport {

    private MatrixReport() {}

    public static String markdown(Analysis analysis) {
        Matrix matrix = Matrix.of(analysis);
        return markdown(matrix.services(), matrix.rows());
    }

    public static String markdown(List<String> services, List<Matrix.Row> rows) {
        List<String> header = new ArrayList<>(List.of("Variable"));
        header.addAll(services);
        header.add("Status");
        StringBuilder out = new StringBuilder();
        append(out, header);
        append(out, header.stream().map(h -> "---").toList());
        for (Matrix.Row row : rows) {
            List<String> cells = new ArrayList<>(List.of(row.name()));
            row.cells().forEach(cell -> cells.add(cell.text(row.sensitive())));
            cells.add(row.status().label());
            append(out, cells);
        }
        return out.toString();
    }

    private static void append(StringBuilder out, List<String> cells) {
        out.append('|');
        cells.forEach(c -> out.append(' ')
                .append(c.replace("\\", "\\\\").replace("|", "\\|").replaceAll("\\R", " ")).append(" |"));
        out.append('\n');
    }
}
