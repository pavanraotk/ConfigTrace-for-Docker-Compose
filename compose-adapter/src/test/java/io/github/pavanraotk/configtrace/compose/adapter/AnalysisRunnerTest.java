package io.github.pavanraotk.configtrace.compose.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.report.Explanation;
import io.github.pavanraotk.configtrace.compose.core.report.Matrix;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import io.github.pavanraotk.configtrace.compose.core.resolution.SourceReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnalysisRunnerTest {

    private static final SourceReader READER = path -> {
        try {
            return Optional.of(Files.readString(path));
        } catch (IOException e) {
            return Optional.empty();
        }
    };

    @TempDir
    Path dir;

    @Test
    void onlyDockerEssentialsAreUsedUnlessTheUserOptsIn() {
        Map<String, String> all = Map.of("PATH", "p", "HOME", "h", "SystemRoot", "w", "DB_HOST", "x", "AWS_SECRET_ACCESS_KEY", "y");
        assertEquals(Map.of("PATH", "p", "HOME", "h", "SystemRoot", "w"), ProcessEnvironment.requiredOnly(all));
    }

    @Test
    void aFileChangedDuringTheCheckIsNeverVerified() throws IOException {
        // Stands in for docker: edits the file as Compose reads it, then reports the original value.
        assumeTrue(Files.isExecutable(Path.of("/bin/sh")));
        Path compose = Files.writeString(dir.resolve("compose.yaml"), "services: {s: {image: x, environment: {A: b}}}");
        String json = "echo '{\"services\":{\"s\":{\"environment\":{\"A\":\"b\"}}}}'\n";
        assertTrue(verified(run(compose, script("steady", json))));
        assertFalse(verified(run(compose, script("editing", "echo '# edit' >> compose.yaml\n" + json))));
    }

    @Test
    void explainsWinnerOverriddenAndGapWithoutRevealingSecrets() {
        Path compose = Path.of(System.getProperty("configtrace.fixtures"), "two-service/compose.yaml");
        Analysis analysis = run(compose, null);
        assertEquals(List.of(
                "LOG_LEVEL → api: DEBUG",
                "Not verified by Docker Compose",
                "Winner: compose.yaml:8  environment: DEBUG",
                "Overridden: api.env:1  env_file: WARN",
                "Overridden: common.env:1  env_file: INFO"), explain(analysis, "LOG_LEVEL", false));
        assertEquals("    DB_HOST comes from .env:1", explain(analysis, "DB_HOST", false).getLast());
        assertTrue(explain(analysis, "APP_PORT", false).getLast().startsWith("compose.yaml:11  services.api.ports[0] refers to APP_PORT"));
        assertFalse(explain(analysis, "DB_PASSWORD", false).toString().contains("synthetic"));
        assertTrue(explain(analysis, "DB_PASSWORD", true).toString().contains("synthetic"));
    }

    private static List<String> explain(Analysis analysis, String name, boolean reveal) {
        Matrix.Row row = Matrix.of(analysis).rows().stream().filter(r -> r.name().equals(name)).findFirst().orElseThrow();
        return Explanation.of(row, row.cells().getFirst(), reveal).stream().map(Explanation.Line::text).toList();
    }

    private Path script(String name, String body) throws IOException {
        Path script = Files.writeString(dir.resolve(name), "#!/bin/sh\n" + body);
        assertTrue(script.toFile().setExecutable(true));
        return script;
    }

    private static Analysis run(Path compose, Path docker) {
        return AnalysisRunner.run(new ResolutionContext(List.of(compose), List.of(), Map.of("PATH", "/usr/bin:/bin")), READER,
                docker == null ? null : new ComposeCli(docker, Duration.ofSeconds(20)), "test", () -> false).analysis();
    }

    private static boolean verified(Analysis analysis) {
        return analysis.services().get("s").variables().get("A").verified();
    }
}
