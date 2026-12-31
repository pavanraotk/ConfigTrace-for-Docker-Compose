package io.github.pavanraotk.configtrace.compose.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pavanraotk.configtrace.compose.adapter.NativeResult.Failure;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Command construction and output handling, without running Docker. */
class NativeResultTest {

    @Test
    void readsEnvironmentAndUndoesDollarEscaping() {
        NativeResult result = NativeConfigParser.parse(
                "{\"services\":{\"s\":{\"environment\":{\"A\":\"a$$b\",\"N\":null,\"E\":\"\",\"L\":\"x\\ny\"}},\"t\":{\"image\":\"x\"}}}");
        assertNull(result.failure());
        Map<String, String> s = result.environments().get("s");
        assertEquals("a$b", s.get("A"));
        assertTrue(s.containsKey("N"));
        assertNull(s.get("N"));
        assertEquals("", s.get("E"));
        assertEquals("x\ny", s.get("L"));
        assertTrue(result.environments().get("t").isEmpty());
        assertFalse(result.toString().contains("a$b"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "[]", "{\"name\":\"x\"}", "text"})
    void unexpectedOutputIsAFailure(String output) {
        assertEquals(Failure.UNREADABLE_OUTPUT, NativeConfigParser.parse(output).failure());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "docker: 'compose' is not a docker command | COMPOSE_MISSING",
        "error while interpolating x: required variable REQ is missing a value: m | REQUIRED_VARIABLE",
        "env file /x/nope.env not found: stat | ENV_FILE",
        "Couldn't find env file: /x | ENV_FILE",
        "failed to read /x/a.env: line 2: unterminated quoted value \"private | ENV_FILE",
        "invalid interpolation format for services.s | INTERPOLATION",
        "yaml: unmarshal errors | INVALID_FILE",
        "something new: private | OTHER",
    })
    void errorsBecomeFixedDescriptions(String stderr, Failure expected) {
        assertEquals(expected, Failure.classify(stderr));
        assertFalse(expected.description().contains("private"));
    }

    @Test
    void onlyEverRunsConfigWithSeparateArguments() {
        Path root = Path.of("/project dir").toAbsolutePath();
        ResolutionContext context = new ResolutionContext(
                List.of(root.resolve("compose.yaml"), root.resolve("$(x).yaml")), List.of(root.resolve("a.env")), Map.of());
        Path docker = root.resolve("docker");
        assertEquals(List.of(docker.toString(), "compose", "--env-file", root.resolve("a.env").toString(),
                "-f", root.resolve("compose.yaml").toString(), "-f", root.resolve("$(x).yaml").toString(),
                "config", "--format", "json"), ComposeCli.arguments(docker, context));
        assertThrows(IllegalArgumentException.class, () -> new ComposeCli(Path.of("docker"), Duration.ofSeconds(1)));
    }
}
