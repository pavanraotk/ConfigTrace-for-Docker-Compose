package io.github.pavanraotk.configtrace.compose.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic.Code;
import io.github.pavanraotk.configtrace.compose.core.model.InterpolatedField;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.ServiceEnvironment;
import io.github.pavanraotk.configtrace.compose.core.model.ValueState;
import io.github.pavanraotk.configtrace.compose.core.report.MatrixReport;
import io.github.pavanraotk.configtrace.compose.core.resolution.ComposeFiles;
import io.github.pavanraotk.configtrace.compose.core.resolution.ComposeRules;
import io.github.pavanraotk.configtrace.compose.core.resolution.EnvironmentResolver;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import io.github.pavanraotk.configtrace.compose.core.resolution.SourceReader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Product brief acceptance cases T01 to T20, checked against the installed Docker Compose. Synthetic data only. */
class AcceptanceTest {

    private static final Path FIXTURES = Path.of(System.getProperty("configtrace.fixtures"));
    private static final SourceReader READER = path -> {
        try {
            return Optional.of(Files.readString(path));
        } catch (IOException e) {
            return Optional.empty();
        }
    };
    private static Path docker;
    private static ComposeRules rules;

    @TempDir
    Path dir;

    @BeforeAll
    static void findDocker() {
        docker = Arrays.stream(System.getenv("PATH").split(File.pathSeparator))
                .map(p -> Path.of(p, File.separatorChar == '\\' ? "docker.exe" : "docker")).filter(Files::isExecutable).map(Path::toAbsolutePath).findFirst().orElse(null);
        if (docker == null && System.getenv("CI") != null) {
            fail("Docker Compose is required in CI: parity must not be skipped silently");
        }
        assumeTrue(docker != null, "docker not found");
        ResolutionContext any = new ResolutionContext(List.of(Path.of("compose.yaml")), List.of(), requiredEnvironment());
        rules = new ComposeCli(docker, Duration.ofSeconds(30)).rules(any, () -> false);
    }

    @Test
    @DisplayName("Product brief fixture: expected table, port gap and provenance")
    void twoServiceFixture() {
        Analysis analysis = verified(FIXTURES.resolve("two-service/compose.yaml"));
        assertVerified(analysis);
        assertValue(analysis, "api", "LOG_LEVEL", "DEBUG", "compose.yaml:8", "api.env:1", "common.env:1");
        assertValue(analysis, "worker", "LOG_LEVEL", "INFO", "common.env:1");
        assertValue(analysis, "api", "DB_HOST", "postgres", "compose.yaml:9");
        assertEquals(".env:1", variable(analysis, "api", "DB_HOST").winner().references().getFirst().source().toString());
        assertValue(analysis, "api", "APP_PORT", "9090", "api.env:2");
        assertNull(variable(analysis, "worker", "DB_HOST"));
        assertNull(variable(analysis, "worker", "APP_PORT"));
        InterpolatedField port = analysis.services().get("api").fields().stream()
                .filter(f -> f.yamlPath().equals("services.api.ports[0]")).findFirst().orElseThrow();
        assertEquals("8080:80", port.value());
        assertEquals("compose.yaml:11", port.location().toString());
        assertEquals("compose.yaml:11", diagnostic(analysis, Code.INTERPOLATION_GAP).location().toString());
        assertEquals("""
                | Variable | api | worker | Status |
                | --- | --- | --- | --- |
                | APP_PORT | 9090 | Absent | Different |
                | DB_HOST | postgres | Absent | Different |
                | DB_PASSWORD | •••••• | •••••• | Masked |
                | LOG_LEVEL | DEBUG | INFO | Different |
                """, MatrixReport.markdown(analysis));
    }

    @Test
    @DisplayName("Semantics fixture: every value is either verified or explicitly unknown")
    void semanticsFixture() {
        Analysis analysis = verified(FIXTURES.resolve("semantics/compose.yaml"));
        assertNoMismatch(analysis);
        List<String> unknown = analysis.services().values().stream().flatMap(s -> s.variables().values().stream())
                .filter(v -> !v.verified()).map(ResolvedVariable::name).toList();
        assertEquals(List.of("BIG", "NUM", "OCT", "UNDERSCORE"), unknown);
    }

    @Test
    @DisplayName("T18 An unquoted date is never verified, whether Compose rewrites or rejects it")
    void unquotedDate() {
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {TS: 2024-01-01}}}");
        assertEquals(ValueState.UNKNOWN, variable(analysis, "s", "TS").state());
        assertNoneVerified(analysis);
        assertTrue(diagnostic(analysis, Code.UNSUPPORTED).message().contains("rewrite or reject"));
        assertVerified(verifiedYaml("services: {s: {image: x, environment: {TS: '2024-01-01'}}}"));
    }

    @Test
    @DisplayName("T01 Single service env file")
    void t01() {
        write("app.env", "# comment\nA=one\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: app.env}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "A", "one", "app.env:2");
    }

    @Test
    @DisplayName("T02 Multiple env files: later definition wins")
    void t02() {
        write("a.env", "A=one\nP=prior\nX=file\nR=${X}\n");
        write("b.env", "A=two\nFROM_EARLIER_FILE=${P}\nX_LATER=${X}\n");
        write(".env", "X=dotenv\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: [a.env, b.env]}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "A", "two", "b.env:1", "a.env:1");
    }

    @Test
    @DisplayName("T02 Lookups inside env files follow the installed version's rules")
    void envFileLookups() {
        write(".env", "INPUT=dotenv\n");
        write("a.env", "INPUT=a\nX=a\nX=a2\nINLINE=a\nBARE=a\n");
        write("b.env", "X=b\nFROM_INPUT=${INPUT}\nFROM_FILES=${X}\nFROM_INLINE=${INLINE}\nGONE=${UNSET-default}\nBARE\nINPUT\n");
        assertVerified(verifiedYaml(
                "services: {s: {image: x, env_file: [a.env, b.env], environment: {INLINE: inline, UNSET: }}}"));

        write("one.env", "X=one\nY=one\n");
        write("two.env", "X=two\nSEEN=${X}\nEARLIER=${Y}\nY=two\nY\n");
        write("compose.yaml", "services: {s: {image: x, environment: {SEEN: , EARLIER: , Y: }}}");
        assertVerified(verified(dir.resolve("compose.yaml"), List.of(dir.resolve("one.env"), dir.resolve("two.env")), Map.of()));
    }

    @Test
    @DisplayName("T03 Inline environment override")
    void t03() {
        write("app.env", "A=one\n");
        Analysis analysis = verifiedYaml("services:\n  s:\n    image: x\n    env_file: app.env\n    environment:\n      A: inline\n");
        assertVerified(analysis);
        assertValue(analysis, "s", "A", "inline", "compose.yaml:6", "app.env:1");
    }

    @Test
    @DisplayName("T04 Project .env is not injected, except where a bare name asks for it")
    void t04() {
        write(".env", "ONLY_DOTENV=x\nASKED=y\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: [ASKED]}}");
        assertVerified(analysis);
        assertNull(variable(analysis, "s", "ONLY_DOTENV"));
        assertValue(analysis, "s", "ASKED", "y", "compose.yaml:1");
        assertEquals(".env:2", variable(analysis, "s", "ASKED").winner().references().getFirst().source().toString());
    }

    @Test
    @DisplayName("T05 Explicit interpolation")
    void t05() {
        write(".env", "HOST=db\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {URL: 'tcp://${HOST}:$HOST', NEST: '${NO:-a${NO2:-b}c}'}}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "URL", "tcp://db:db", "compose.yaml:1");
        assertValue(analysis, "s", "NEST", "abc", "compose.yaml:1");
    }

    @Test
    @DisplayName("T06 Process environment override")
    void t06() {
        write(".env", "HOST=dotenv\nDERIVED=${HOST}\n");
        write("compose.yaml", "services: {s: {image: x, environment: {H: '${HOST}', D: '${DERIVED}'}}}");
        Analysis analysis = verified(dir.resolve("compose.yaml"), List.of(), Map.of("HOST", "process"));
        assertVerified(analysis);
        assertValue(analysis, "s", "H", "process", "compose.yaml:1");
        assertValue(analysis, "s", "D", "process", "compose.yaml:1");
        assertNull(variable(analysis, "s", "H").winner().references().getFirst().source());
    }

    @Test
    @DisplayName("T07 Explicit interpolation env files replace .env; the last one wins")
    void t07() {
        write(".env", "ONLY_DOTENV=x\nHOST=dotenv\n");
        write("one.env", "HOST=one\nSHARED=first\n");
        write("two.env", "HOST=two\nSHARED=second\nSEEN=${SHARED}\n");
        write("compose.yaml", "services: {s: {image: x, environment: {H: '${HOST}', O: '${ONLY_DOTENV}', S: '${SEEN}'}}}");
        Analysis analysis = verified(dir.resolve("compose.yaml"), List.of(dir.resolve("one.env"), dir.resolve("two.env")), Map.of());
        assertVerified(analysis);
        assertValue(analysis, "s", "H", "two", "compose.yaml:1");
        assertEquals(ValueState.EMPTY, variable(analysis, "s", "O").state());
    }

    @Test
    @DisplayName("T08 Missing variable")
    void t08() {
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {A: '${NOPE}'}}}");
        assertVerified(analysis);
        assertEquals(ValueState.EMPTY, variable(analysis, "s", "A").state());
        assertNotNull(diagnostic(analysis, Code.MISSING_VARIABLE));
    }

    @Test
    @DisplayName("T09 Default expression")
    void t09() {
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {A: '${NOPE:-fallback}'}}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "A", "fallback", "compose.yaml:1");
        assertTrue(variable(analysis, "s", "A").winner().defaulted());
    }

    @Test
    @DisplayName("T10 Empty, unset and absent are distinguished")
    void t10() {
        write("app.env", "REMOVED=from-file\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: app.env, environment: {EMPTY: '', UNSET: , REMOVED: }}}");
        assertVerified(analysis);
        assertEquals(ValueState.EMPTY, variable(analysis, "s", "EMPTY").state());
        assertEquals(ValueState.UNSET, variable(analysis, "s", "UNSET").state());
        assertEquals(ValueState.UNSET, variable(analysis, "s", "REMOVED").state());
        assertNull(variable(analysis, "s", "NOT_DECLARED"));
    }

    @Test
    @DisplayName("T11 Required variable missing")
    void t11() {
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {A: '${NOPE:?private text}', B: ok}}}");
        assertEquals(ValueState.UNKNOWN, variable(analysis, "s", "A").state());
        assertNotNull(diagnostic(analysis, Code.REQUIRED_VARIABLE_MISSING));
        assertNoneVerified(analysis);
        assertFalse(analysis.toString().contains("private text"));
    }

    @Test
    @DisplayName("T12 Escaped dollar sign")
    void t12() {
        write(".env", "HOST=db\n");
        write("app.env", "E=a$$b\nS='${HOST}'\nQ=\"\\$HOST\"\nT=cost$\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: app.env, environment: {A: '$${HOST}', B: 'a$ b', C: '$1'}}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "A", "${HOST}", "compose.yaml:1");
        assertValue(analysis, "s", "S", "${HOST}", "app.env:2");
    }

    @Test
    @DisplayName("T13 Environment list syntax")
    void t13() {
        write(".env", "HOST=db\n");
        Analysis analysis = verifiedYaml("services:\n  s:\n    image: x\n    environment:\n      - A=b=c\n      - E=\n      - U\n      - D=1\n      - D=2\n      - ${HOST}_X=v\n");
        assertVerified(analysis);
        assertValue(analysis, "s", "A", "b=c", "compose.yaml:5");
        assertValue(analysis, "s", "D", "2", "compose.yaml:9", "compose.yaml:8");
        assertValue(analysis, "s", "db_X", "v", "compose.yaml:10");
    }

    @Test
    @DisplayName("T14 Environment map syntax")
    void t14() {
        Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {S: text, Q: '1.50', I: 42, F: 8.5, B: True, Y: yes, IP: 127.0.0.1, T: 10s}}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "B", "true", "compose.yaml:1");
    }

    @Test
    @DisplayName("T15 Service-only interpolation input")
    void t15() {
        write("app.env", "PORT=9090\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: app.env, environment: {URL: 'http://h:${PORT}'}}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "URL", "http://h:", "compose.yaml:1");
        assertNotNull(diagnostic(analysis, Code.INTERPOLATION_GAP));
    }

    @Test
    @DisplayName("T16 Multiple services resolve independently")
    void t16() {
        write("a.env", "A=a\n");
        write("b.env", "A=b\nC=${A}\n");
        Analysis analysis = verifiedYaml("services: {one: {image: x, env_file: a.env}, two: {image: x, env_file: b.env}, three: {image: x}}");
        assertVerified(analysis);
        assertValue(analysis, "one", "A", "a", "a.env:1");
        assertValue(analysis, "two", "A", "b", "b.env:1");
        assertTrue(analysis.services().get("three").variables().isEmpty());
    }

    @Test
    @DisplayName("T17 Missing required env file")
    void t17() {
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: nope.env, environment: {A: b}}}");
        assertEquals(Diagnostic.Severity.ERROR, diagnostic(analysis, Code.MISSING_FILE).severity());
        assertFalse(analysis.services().get("s").complete());
        assertNoneVerified(analysis);
    }

    @Test
    @DisplayName("T18 Unsupported constructs become unknown; include and extends never reach the CLI")
    void t18() {
        Analysis merge = verifiedYaml("x-a: &a {K: v}\nservices: {s: {image: x, environment: {<<: *a, Z: z}}, t: {image: x, environment: *a}}");
        assertEquals(ValueState.UNKNOWN, variable(merge, "s", "Z").state());
        assertEquals(ValueState.UNKNOWN, variable(merge, "s", "K").state());
        assertEquals(ValueState.UNKNOWN, variable(merge, "t", "K").state());
        assertNotNull(diagnostic(merge, Code.UNSUPPORTED));

        for (String yaml : List.of(
                "include: [other.yaml]\nservices: {s: {image: x, environment: {A: b}}}",
                "services: {s: {extends: {file: o.yaml, service: b}, environment: {A: b}}}")) {
            Analysis analysis = verifiedYaml(yaml);
            assertFalse(analysis.nativeCheckAllowed());
            assertNotNull(diagnostic(analysis, Code.UNSUPPORTED));
            assertNoneVerified(analysis);
        }
        write("raw.env", "A=${B}\n");
        Analysis raw = verifiedYaml("services: {s: {image: x, env_file: [{path: raw.env, format: raw}]}}");
        assertEquals(ValueState.UNKNOWN, variable(raw, "s", "A").state());

        for (String tagged : List.of("{A: !reset null}", "!override {A: b}")) {
            write("compose.override.yaml", "services: {s: {environment: " + tagged + "}}");
            Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {A: b}}}");
            assertEquals(ValueState.UNKNOWN, variable(analysis, "s", "A").state());
            assertNotNull(diagnostic(analysis, Code.UNSUPPORTED));
        }
    }

    @Test
    @DisplayName("T19 Sensitive values never appear in reports, diagnostics or toString")
    void t19() {
        String secret = "synthetic-hunter2";
        write(".env", "DB_PASSWORD=" + secret + "\n");
        write("app.env", "API_TOKEN=" + secret + "\n");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: app.env, environment: {DB_PASSWORD: , URL: 'pg://u:${DB_PASSWORD}@h'}}}");
        assertVerified(analysis);
        assertFalse(MatrixReport.markdown(analysis).contains(secret));
        assertFalse(analysis.toString().contains(secret));

        // Compose itself prints this value in its error message.
        write("app.env", "API_TOKEN=\"" + secret + "\n");
        Analysis broken = verifiedYaml("services: {s: {image: x, env_file: app.env}}");
        assertNoneVerified(broken);
        assertNotNull(diagnostic(broken, Code.INVALID_SYNTAX));
        assertFalse(broken.toString().contains(secret));
    }

    @Test
    @DisplayName("T20 Native mismatch, absence or failure never yields a verified value")
    void t20() {
        Analysis analysis = resolve(FIXTURES.resolve("two-service/compose.yaml"), List.of(), Map.of());
        Map<String, String> worker = new HashMap<>(Map.of("LOG_LEVEL", "SOMETHING_ELSE", "SURPRISE", "x"));
        Analysis result = NativeVerifier.reconcile(analysis, new NativeResult(Map.of("worker", worker), null));
        assertNoneVerified(result);
        ResolvedVariable level = variable(result, "worker", "LOG_LEVEL");
        assertEquals(ValueState.UNKNOWN, level.state());
        assertNull(level.value());
        assertEquals("common.env:1", level.winner().location().toString());
        assertEquals(ValueState.UNKNOWN, variable(result, "worker", "SURPRISE").state());
        assertNotNull(diagnostic(result, Code.NATIVE_MISMATCH));

        ResolutionContext context = context(FIXTURES.resolve("two-service/compose.yaml"), List.of(), Map.of());
        Analysis unavailable = NativeVerifier.verify(
                analysis, context, new ComposeCli(Path.of("/nonexistent/docker").toAbsolutePath(), Duration.ofSeconds(5)), () -> false);
        assertNoneVerified(unavailable);
        assertEquals("DEBUG", variable(unavailable, "api", "LOG_LEVEL").value());
        Analysis cancelled = NativeVerifier.verify(analysis, context, new ComposeCli(docker, Duration.ofSeconds(30)), () -> true);
        assertNoneVerified(cancelled);
    }

    @Test
    @DisplayName("O01 Override environment merges by name, across map and list forms")
    void overrideEnvironment() {
        String map = "{A: base, K: base, GONE: base, DOT: base}";
        String list = "[A=base, K=base, GONE=base, DOT=base]";
        write(".env", "DOT=dotenv\n");
        for (String base : List.of(map, list)) {
            for (String override : List.of("{A: over, N: new, GONE: , DOT: }", "[A=over, N=new, GONE, DOT]")) {
                write("compose.override.yaml", "services:\n  s:\n    environment: " + override + "\n  added: {image: x, environment: {Q: r}}\n");
                Analysis analysis = verifiedYaml("services: {s: {image: x, environment: " + base + "}}");
                assertVerified(analysis);
                assertValue(analysis, "s", "A", "over", "compose.override.yaml:3", "compose.yaml:1");
                assertValue(analysis, "s", "K", "base", "compose.yaml:1");
                assertValue(analysis, "s", "DOT", "dotenv", "compose.override.yaml:3", "compose.yaml:1");
                assertEquals(ValueState.UNSET, variable(analysis, "s", "GONE").state());
                assertValue(analysis, "added", "Q", "r", "compose.override.yaml:4");
            }
        }
    }

    @Test
    @DisplayName("O02 Override env_file is appended, but never outranks environment")
    void overrideEnvFiles() {
        write("a.env", "X=a\nI=file\n");
        write("b.env", "X=b\nSEEN=${X}\n");
        write("compose.override.yaml", "services: {s: {env_file: b.env}}");
        Analysis analysis = verifiedYaml("services: {s: {image: x, env_file: a.env, environment: {I: inline}}}");
        assertVerified(analysis);
        assertValue(analysis, "s", "X", "b", "b.env:1", "a.env:1");
        assertValue(analysis, "s", "I", "inline", "compose.yaml:1", "a.env:2");
    }

    @Test
    @DisplayName("O03 A repeated env_file keeps its first position and last options")
    void repeatedEnvFile() {
        write("a.env", "X=a\n");
        write("b.env", "X=b\n");
        String base = "services: {s: {image: x, env_file: [a.env, b.env%s]}}";
        assertRepeated(base.formatted(", a.env"), "b");
        assertRepeated(base.formatted(", ./a.env"), "a");
        write("compose.override.yaml", "services: {s: {env_file: a.env}}");
        assertRepeated(base.formatted(""), "b");
        write("compose.override.yaml", "services: {s: {env_file: [{path: nope.env, required: false}]}}");
        assertVerified(verifiedYaml("services: {s: {image: x, env_file: nope.env}}"));
    }

    private void assertRepeated(String yaml, String expected) {
        Analysis analysis = verifiedYaml(yaml);
        assertVerified(analysis);
        assertEquals(expected, variable(analysis, "s", "X").value());
    }

    @Test
    @DisplayName("O04 Empty overrides change nothing")
    void emptyOverrides() {
        for (String override : List.of("", "# nothing\n", "services: {s: }", "services: {s: {environment: }}")) {
            write("compose.override.yaml", override);
            Analysis analysis = verifiedYaml("services: {s: {image: x, environment: {A: base}}}");
            assertVerified(analysis);
            assertValue(analysis, "s", "A", "base", "compose.yaml:1");
        }
    }

    @Test
    @DisplayName("O05 Discovery follows Compose, and leaving out an override is reported")
    void discovery() {
        write("docker-compose.yml", "services: {}");
        write("docker-compose.override.yml", "services: {}");
        write("compose.override.yaml", "services: {}");
        assertEquals(dir.resolve("compose.override.yaml"),
                ComposeFiles.defaultOverride(dir.resolve("docker-compose.yml"), READER).orElseThrow());
        write("compose.yaml", "services: {s: {image: x}}");
        assertTrue(ComposeFiles.defaultOverride(dir.resolve("docker-compose.yml"), READER).isEmpty());

        Analysis alone = EnvironmentResolver.resolve(
                new ResolutionContext(List.of(dir.resolve("compose.yaml")), List.of(), Map.of()), READER);
        assertTrue(diagnostic(alone, Code.UNSUPPORTED).message().contains("compose.override.yaml is not included"));
    }

    // Helpers

    private void write(String name, String content) {
        try {
            Files.writeString(dir.resolve(name), content);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Analysis verifiedYaml(String yaml) {
        write("compose.yaml", yaml);
        return verified(dir.resolve("compose.yaml"));
    }

    private static Analysis verified(Path file) {
        return verified(file, List.of(), Map.of());
    }

    private static Analysis verified(Path file, List<Path> envFiles, Map<String, String> process) {
        return NativeVerifier.verify(resolve(file, envFiles, process), context(file, envFiles, process),
                new ComposeCli(docker, Duration.ofSeconds(30)), () -> false);
    }

    private static Analysis resolve(Path file, List<Path> envFiles, Map<String, String> process) {
        return EnvironmentResolver.resolve(context(file, envFiles, process), READER);
    }

    private static Map<String, String> requiredEnvironment() {
        return ProcessEnvironment.requiredOnly(System.getenv());
    }

    private static ResolutionContext context(Path file, List<Path> envFiles, Map<String, String> process) {
        List<Path> files = Stream.concat(Stream.of(file), ComposeFiles.defaultOverride(file, READER).stream()).toList();
        Map<String, String> environment = new HashMap<>(process);
        environment.putAll(requiredEnvironment());
        return new ResolutionContext(files, envFiles, environment, rules);
    }

    private static ResolvedVariable variable(Analysis analysis, String service, String name) {
        return analysis.services().get(service).variables().get(name);
    }

    private static Diagnostic diagnostic(Analysis analysis, Code code) {
        return analysis.diagnostics().stream().filter(d -> d.code() == code).findFirst()
                .orElseGet(() -> fail("No " + code + " in " + analysis.diagnostics()));
    }

    private static void assertValue(Analysis analysis, String service, String name, String value, String winner, String... overridden) {
        ResolvedVariable variable = variable(analysis, service, name);
        assertEquals(value, variable.value(), name);
        assertEquals(winner, variable.winner().location().toString(), name);
        assertEquals(List.of(overridden), variable.overridden().stream().map(d -> d.location().toString()).toList(), name);
    }

    private static void assertNoMismatch(Analysis analysis) {
        assertTrue(analysis.diagnostics().stream().noneMatch(d -> d.code() == Code.NATIVE_MISMATCH || d.code() == Code.NOT_VERIFIED),
                () -> analysis.diagnostics().toString());
    }

    private static void assertVerified(Analysis analysis) {
        assertNoMismatch(analysis);
        for (ServiceEnvironment service : analysis.services().values()) {
            assertTrue(service.complete());
            service.variables().values().forEach(v -> assertTrue(v.verified(), v::toString));
        }
    }

    private static void assertNoneVerified(Analysis analysis) {
        analysis.services().values().forEach(s -> s.variables().values().forEach(v -> assertFalse(v.verified(), v::toString)));
    }
}
