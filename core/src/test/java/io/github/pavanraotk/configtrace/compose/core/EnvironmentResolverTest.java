package io.github.pavanraotk.configtrace.compose.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pavanraotk.configtrace.compose.core.masking.SensitiveNames;
import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic.Code;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.ValueState;
import io.github.pavanraotk.configtrace.compose.core.report.Explanation;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import io.github.pavanraotk.configtrace.compose.core.report.MatrixReport;
import io.github.pavanraotk.configtrace.compose.core.resolution.ComposeRules;
import io.github.pavanraotk.configtrace.compose.core.resolution.EnvironmentResolver;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Resolution, masking and reporting on in-memory files: no disk access and no Docker. */
class EnvironmentResolverTest {

    private static final Path ROOT = Path.of("/project").toAbsolutePath();

    private final Map<Path, String> files = new HashMap<>();

    private void file(String name, String content) {
        files.put(ROOT.resolve(name), content);
    }

    private Analysis resolve(List<String> envFiles, Map<String, String> process) {
        return EnvironmentResolver.resolve(
                new ResolutionContext(List.of(ROOT.resolve("compose.yaml")), envFiles.stream().map(ROOT::resolve).toList(), process),
                path -> Optional.ofNullable(files.get(path)));
    }

    private Analysis resolve(List<String> envFiles, ComposeRules rules) {
        return EnvironmentResolver.resolve(
                new ResolutionContext(List.of(ROOT.resolve("compose.yaml")), envFiles.stream().map(ROOT::resolve).toList(), Map.of(), rules),
                path -> Optional.ofNullable(files.get(path)));
    }

    private Analysis resolve(String yaml) {
        file("compose.yaml", yaml);
        return resolve(List.of(), Map.of());
    }

    private static ResolvedVariable variable(Analysis analysis, String name) {
        return analysis.services().get("s").variables().get(name);
    }

    private static List<Code> codes(Analysis analysis) {
        return analysis.diagnostics().stream().map(d -> d.code()).toList();
    }

    @ParameterizedTest
    @CsvSource({
        "2.34.0-desktop.1, BEFORE_2_35", "v2.35.0, BEFORE_2_39", "2.38.2, BEFORE_2_39", "2.39.0, CURRENT", "2.40.3, CURRENT",
        "5.1.3, CURRENT", "v5.8.1, CURRENT", "'', CURRENT", "dev, CURRENT"
    })
    void rulesFollowTheComposeVersion(String version, ComposeRules expected) {
        assertEquals(expected, ComposeRules.of(version + "\n"));
    }

    @ParameterizedTest
    @CsvSource({
        // Within b.env: X is in .env and both files, Y only in both files, Z also inline. Then ${X} within two.env.
        "BEFORE_2_35, a, a, a, one", "BEFORE_2_39, dotenv, b, inline, one", "CURRENT, dotenv, b, inline, two"
    })
    void envFileLookupsDependOnTheRules(ComposeRules rules, String x, String y, String z, String second) {
        file(".env", "X=dotenv\n");
        file("a.env", "X=a\nY=a\nZ=a\n");
        file("b.env", "X=b\nY=b\nZ=b\nSEEN_X=${X}\nSEEN_Y=${Y}\nSEEN_Z=${Z}\n");
        file("compose.yaml", "services: {s: {env_file: [a.env, b.env], environment: {Z: inline}}}");
        Analysis analysis = resolve(List.of(), rules);
        assertEquals(List.of(x, y, z), Stream.of("SEEN_X", "SEEN_Y", "SEEN_Z").map(n -> variable(analysis, n).value()).toList());

        file("one.env", "X=one\n");
        file("two.env", "X=two\nSEEN=${X}\n");
        file("compose.yaml", "services: {s: {environment: {SEEN: }}}");
        assertEquals(second, variable(resolve(List.of("one.env", "two.env"), rules), "SEEN").value());
    }

    @Test
    void anUnreadableInputMakesEnvFileLookupsUnknown() {
        file("a.env", "X=a\nSEEN=${X}\n");
        file("compose.yaml", "services: {s: {env_file: a.env}}");
        for (ComposeRules rules : List.of(ComposeRules.BEFORE_2_39, ComposeRules.CURRENT)) {
            assertEquals(ValueState.UNKNOWN, variable(resolve(List.of("nope.env"), rules), "SEEN").state());
        }
    }

    @Test
    void nothingIsVerifiedWithoutDockerCompose() {
        assertFalse(variable(resolve("services: {s: {environment: {A: b}}}"), "A").verified());
    }

    @Test
    void unreadableEnvFileMakesOnlyEnvFileValuesUnknown() {
        file("a.env", "A=file\nB=file\n");
        Analysis analysis = resolve("services: {s: {env_file: [a.env, gone.env], environment: {B: inline}}}");
        assertEquals(ValueState.UNKNOWN, variable(analysis, "A").state());
        assertNull(variable(analysis, "A").value());
        assertEquals("inline", variable(analysis, "B").value());
        assertEquals(List.of(Code.MISSING_FILE), codes(analysis));
    }

    @Test
    void unreadableInterpolationFileMakesLookupsUnknownRatherThanMissing() {
        file("compose.yaml", "services: {s: {environment: {A: '${X}', B: '${P}', C: plain}}}");
        Analysis analysis = resolve(List.of("gone.env"), Map.of("P", "process"));
        assertEquals(ValueState.UNKNOWN, variable(analysis, "A").state());
        assertEquals("process", variable(analysis, "B").value());
        assertEquals("plain", variable(analysis, "C").value());
        assertFalse(codes(analysis).contains(Code.MISSING_VARIABLE));
    }

    @Test
    void composeSettingsInTheProcessEnvironmentAreRemoved() {
        ResolutionContext context = new ResolutionContext(
                List.of(ROOT.resolve("compose.yaml")), List.of(), Map.of("COMPOSE_FILE", "other.yaml", "A", "b"));
        assertEquals(Map.of("A", "b"), context.processEnvironment());
        assertThrows(IllegalArgumentException.class, () -> new ResolutionContext(List.of(), List.of(), Map.of()));
    }

    @Test
    void envFilePathMayUseInterpolationButNotAHomeShortcut() {
        file(".env", "NAME=a\n");
        file("a.env", "A=1\n");
        assertEquals("1", variable(resolve("services: {s: {env_file: '${NAME}.env'}}"), "A").value());
        assertFalse(resolve("services: {s: {env_file: '~/a.env'}}").services().get("s").complete());
    }

    @Test
    void missingComposeFileIsReported() {
        Analysis analysis = resolve(List.of(), Map.of());
        assertEquals(List.of(Code.MISSING_FILE), codes(analysis));
        assertFalse(analysis.nativeCheckAllowed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DB_PASSWORD", "apiToken", "client-secret", "AWS_ACCESS_KEY_ID", "my.api.key", "APIKEY"})
    void sensitiveNames(String name) {
        assertTrue(SensitiveNames.matches(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOG_LEVEL", "DB_HOST", "KEYBOARD", "MONKEY"})
    void ordinaryNames(String name) {
        assertFalse(SensitiveNames.matches(name));
    }

    @Test
    void valuesBuiltFromASecretAreMaskedInEveryService() {
        file(".env", "DB_PASSWORD=private\n");
        String report = MatrixReport.markdown(resolve(
                "services: {s: {environment: {URL: 'pg://${DB_PASSWORD}@h'}}, t: {environment: {URL: 'pg://private@h'}}}"));
        assertFalse(report.contains("private"));
    }

    /** Every route a secret can take to a variable with an ordinary name, under every Compose version's rules. */
    @ParameterizedTest
    @EnumSource(ComposeRules.class)
    void secretsPassedThroughOtherVariablesAreMasked(ComposeRules rules) {
        file(".env", "DB_PASSWORD=private\nALIAS=${DB_PASSWORD}\nSECOND=x${ALIAS}\nPLAIN=visible\n");
        file("s.env", "API_TOKEN=private\nLOCAL=$API_TOKEN\nCHAINED=$LOCAL\nFROM_INPUT=$SECOND\nBEATEN=$ALIAS\nALIAS\n");
        file("compose.yaml", """
                services:
                  s:
                    env_file: s.env
                    environment:
                      ONE: ${ALIAS}
                      TWO: pg://${SECOND}@h
                      DEFAULTED: ${NOPE:-$ALIAS}
                      BEATEN: inline
                      SECOND:
                      ORDINARY: ${PLAIN}
                  t:
                    environment: ["LISTED=${ALIAS}", "ONE=private"]
                """);
        Matrix matrix = Matrix.of(resolve(List.of(), rules));
        for (Matrix.Row row : matrix.rows()) {
            boolean expected = !row.name().equals("ORDINARY");
            assertEquals(expected, row.sensitive(), row.name());
            for (Matrix.Cell cell : row.cells()) {
                assertFalse(cell.text(row.sensitive()).contains("private"), row.name());
                assertFalse(Explanation.of(row, cell, false).stream().anyMatch(l -> l.text().contains("private")), row.name());
            }
        }
        String report = MatrixReport.markdown(matrix.services(), matrix.rows());
        assertFalse(report.contains("private"), report);
        assertTrue(report.contains("| ORDINARY | visible |"), report);
    }

    @Test
    void everyStatusIsDerivedFromTheCells() {
        Matrix matrix = Matrix.of(resolve("""
                services:
                  s: {environment: {SAME: a, DIFF: a, EMPTY: '', GONE: , LITERAL: Absent, TOKEN: a, UNK: 0755}}
                  t: {environment: {SAME: a, DIFF: b, GONE: a, TOKEN: b, UNK: a}}
                """));
        Map<String, Matrix.Status> statuses = new HashMap<>();
        matrix.rows().forEach(row -> statuses.put(row.name(), row.status()));
        assertEquals(Map.of("SAME", Matrix.Status.SAME, "DIFF", Matrix.Status.DIFFERENT, "EMPTY", Matrix.Status.DIFFERENT,
                "GONE", Matrix.Status.MISSING, "LITERAL", Matrix.Status.DIFFERENT, "TOKEN", Matrix.Status.MASKED,
                "UNK", Matrix.Status.UNKNOWN), statuses);
    }

    @Test
    void revealedStatusAndMissingValuesAreDerivedFromTheCells() {
        Matrix matrix = Matrix.of(resolve("""
                services:
                  s: {environment: {TOKEN: a, GONE: , ONLY: a, UNK: 0755}}
                  t: {environment: {TOKEN: b, GONE: a, UNK: a}}
                """));
        Map<String, Matrix.Row> rows = new HashMap<>();
        matrix.rows().forEach(row -> rows.put(row.name(), row));
        assertEquals(Matrix.Status.MASKED, rows.get("TOKEN").status(true));
        assertEquals(Matrix.Status.DIFFERENT, rows.get("TOKEN").status(false));
        assertTrue(rows.get("GONE").missingSomewhere());
        assertTrue(rows.get("ONLY").missingSomewhere());
        assertFalse(rows.get("TOKEN").missingSomewhere());
        assertFalse(rows.get("UNK").missingSomewhere());
    }

    @Test
    void reportEscapesMarkdown() {
        String report = MatrixReport.markdown(resolve("services: {s: {environment: {A: \"x|y\\nz\"}}}"));
        assertTrue(report.contains("| A | x\\|y z | Same |"), report);
    }
}
