package io.github.pavanraotk.configtrace.compose.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.ServiceEnvironment;
import io.github.pavanraotk.configtrace.compose.core.model.ValueState;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import io.github.pavanraotk.configtrace.compose.core.report.VariableGroup;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class VariableGroupTest {

    private static final ServiceEnvironment SERVICE = new ServiceEnvironment("s", new TreeMap<>(), true, List.of());

    private static ResolvedVariable value(ValueState state, String value, boolean verified) {
        return new ResolvedVariable("X", state, value, null, List.of(), verified);
    }

    private static Matrix.Row row(String name, boolean sensitive, Matrix.Status status, ResolvedVariable... variables) {
        return new Matrix.Row(name, sensitive, Arrays.stream(variables).map(v -> new Matrix.Cell(SERVICE, v)).toList(), status);
    }

    private static List<String> groups(String... names) {
        return VariableGroup.of(Stream.of(names).map(n -> row(n, false, Matrix.Status.SAME)).toList()).stream()
                .map(g -> g.prefix() + g.rows().stream().map(Matrix.Row::name).toList()).toList();
    }

    @Test
    void groupsNamesThatShareTheTextBeforeTheFirstUnderscore() {
        assertEquals(List.of("null[APP_PORT]", "DB_[DB_HOST, DB_POOL_SIZE]", "null[DEBUG]"),
                groups("APP_PORT", "DB_HOST", "DB_POOL_SIZE", "DEBUG"));
    }

    @Test
    void namesWithoutAPrefixStayOnTheirOwn() {
        assertEquals(List.of("null[DB]", "DB_[DB_A, DB_B]", "null[_A]", "null[_B]", "null[db_a]"),
                groups("DB", "DB_A", "DB_B", "_A", "_B", "db_a"));
    }

    @Test
    void summaryNeverHidesMaskedMissingUnknownOrUnverifiedVariables() {
        ResolvedVariable a = value(ValueState.VALUE, "a", true);
        ResolvedVariable b = value(ValueState.VALUE, "b", true);
        ResolvedVariable unverified = value(ValueState.VALUE, "a", false);
        ResolvedVariable unknown = value(ValueState.UNKNOWN, null, false);
        var group = new VariableGroup("X_", List.of(
                row("X_1", false, Matrix.Status.SAME, a, a),
                row("X_2", false, Matrix.Status.SAME, unverified, unverified),
                row("X_3", false, Matrix.Status.DIFFERENT, a, null),
                row("X_4", false, Matrix.Status.UNKNOWN, unknown, a),
                row("X_5", true, Matrix.Status.MASKED, a, b)));
        assertEquals("1 unknown · 1 different · 1 missing · 1 masked · 1 not verified · 2 same",
                group.summary(Matrix.Row::sensitive));
        assertEquals("1 unknown · 2 different · 1 missing · 1 not verified · 2 same", group.summary(row -> false));
    }
}
