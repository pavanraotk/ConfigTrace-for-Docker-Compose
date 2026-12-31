package io.github.pavanraotk.configtrace.compose.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.pavanraotk.configtrace.compose.core.interpolation.Interpolator;
import io.github.pavanraotk.configtrace.compose.core.interpolation.Interpolator.Binding;
import io.github.pavanraotk.configtrace.compose.core.interpolation.Interpolator.Result;
import io.github.pavanraotk.configtrace.compose.core.model.Reference.Outcome;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Expected values were observed in Docker Compose 2.34; see docs/compose-semantics.md. */
class InterpolatorTest {

    private static final Map<String, String> VARIABLES = Map.of("SET", "value", "BLANK", "", "_a1", "x");

    private static Result evaluate(String template) {
        return Interpolator.evaluate(template, name -> VARIABLES.containsKey(name) ? new Binding(VARIABLES.get(name), null, false) : null);
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', value = {
        "plain, plain",
        "$SET, value",
        "a${SET}b$SET, avaluebvalue",
        "$_a1-, x-",
        "${NO:-d}, d",
        "${NO-d}, d",
        "${BLANK:-d}, d",
        "${BLANK-d}, ``",
        "${SET:-d}, value",
        "${SET:+alt}, alt",
        "${BLANK:+alt}, ``",
        "${BLANK+alt}, alt",
        "${NO+alt}, ``",
        "${SET:?e}, value",
        "${BLANK?e}, ``",
        "${NO:-a${NO:-b}c}, abc",
        "${NO:-${SET}}, value",
        "${NO:-a:b}, a:b",
        "$${SET}, ${SET}",
        "$$SET, $SET",
        "${NO:-a$$b}, a$b",
        "$1, $1",
        "a$ b, a$ b",
        "a$, a$",
        "${NO}, ``",
    })
    void evaluatesLikeCompose(String template, String expected) {
        assertEquals(expected, evaluate(template).value());
        assertNull(evaluate(template).error());
    }

    @ParameterizedTest
    @ValueSource(strings = {"${", "${SET", "${}", "${a.b}", "${1}", "${SET:}", "${SET:x}", "${NO:-${SET}", "${NO:?e}", "${BLANK:?e}"})
    void reportsErrorsInsteadOfGuessing(String template) {
        assertNull(evaluate(template).value());
        assertNotNull(evaluate(template).error());
    }

    @Test
    void recordsHowEachVariableWasUsed() {
        assertEquals(List.of(Outcome.RESOLVED, Outcome.DEFAULTED, Outcome.MISSING, Outcome.ALTERNATE),
                evaluate("$SET${NO:-d}$NO${SET:+a}").references().stream().map(r -> r.outcome()).toList());
        assertEquals(List.of("NO"), evaluate("${NO:-d}").references().stream().map(r -> r.name()).toList());
        // The default is not evaluated when it is not needed.
        assertEquals(List.of("SET"), evaluate("${SET:-${NO}}").references().stream().map(r -> r.name()).toList());
    }

    @Test
    void errorsNeverRepeatTheAuthorsMessage() {
        Result result = evaluate("${NO:?private}");
        assertEquals("Required variable NO is not set", result.error());
        assertFalse(result.toString().contains("private"));
    }

    @Test
    void variablesControlledByComposeAreNotGuessed() {
        assertNotNull(evaluate("${COMPOSE_PROJECT_NAME}").error());
        assertNotNull(Interpolator.evaluate("$X", name -> new Binding(null, null, false)).error());
    }

    @Test
    void stopsAtExcessiveNesting() {
        assertNotNull(evaluate("${NO:-".repeat(500) + "}".repeat(500)).error());
    }
}
