package io.github.pavanraotk.configtrace.compose.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pavanraotk.configtrace.compose.core.parser.ComposeFileParser;
import io.github.pavanraotk.configtrace.compose.core.parser.ComposeModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ComposeFileParserTest {

    private static ComposeModel parse(String yaml) {
        return ComposeFileParser.parse("compose.yaml", yaml, false);
    }

    private static ComposeModel.Service service(String body) {
        return parse("services: {s: {" + body + "}}").services().getFirst();
    }

    @Test
    void recordsTheLineOfEveryDeclaration() {
        ComposeModel.Service service = parse("""
                services:
                  s:
                    env_file:
                      - a.env
                      - path: b.env
                        required: false
                    environment:
                      A: 1
                    ports:
                      - "${PORT}:80"
                """).services().getFirst();
        assertEquals("[compose.yaml:4, compose.yaml:5]", service.envFiles().stream().map(f -> f.location()).toList().toString());
        assertTrue(service.envFiles().get(0).required());
        assertFalse(service.envFiles().get(1).required());
        assertEquals("[Entry compose.yaml:8]", service.environment().toString());
        assertEquals("[services.s.ports[0] compose.yaml:10]", service.expressions().toString());
    }

    @ParameterizedTest
    @CsvSource({"text, text", "'\"1.50\"', 1.50", "42, 42", "-5, -5", "8.5, 8.5", "True, true", "yes, yes", "127.0.0.1, 127.0.0.1", "10s, 10s", "'\"\"', ''"})
    void readsScalarsComposeKeeps(String yaml, String expected) {
        ComposeModel.Entry entry = service("environment: {A: " + yaml + "}").environment().getFirst();
        assertFalse(entry.unknown());
        assertEquals(expected, entry.template());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.50", "0755", "0x1F", "0o17", "1_000", "1e3", "+5", ".inf", "2024-01-01", "{a: b}", "[a]", "!reset null", "&x v"})
    void valuesComposeMayRewriteAreUnknown(String yaml) {
        assertTrue(service("environment: {A: " + yaml + "}").environment().getFirst().unknown());
        assertFalse(parse("services: {s: {environment: {A: " + yaml + "}}}").diagnostics().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "~", "null", "NULL"})
    void nullMeansNoValue(String yaml) {
        ComposeModel.Entry entry = service("environment: {A: " + yaml + "}").environment().getFirst();
        assertFalse(entry.unknown());
        assertEquals(null, entry.template());
    }

    @ParameterizedTest
    @ValueSource(strings = {"env_file: [{path: a, format: raw}]", "env_file: &x a.env", "env_file: [1]"})
    void unsupportedEnvFilesMakeTheServiceIncomplete(String body) {
        assertFalse(service(body).envFilesComplete());
        assertTrue(service(body).environmentComplete());
    }

    @ParameterizedTest
    @ValueSource(strings = {"environment: !override {A: b}", "environment: text", "environment: [1]", "<<: {A: b}"})
    void unsupportedEnvironmentMakesTheServiceIncomplete(String body) {
        assertFalse(service(body).environmentComplete());
    }

    @ParameterizedTest
    @ValueSource(strings = {"include: [a.yaml]", "services: {s: {extends: {service: t}}}", "a: [", "- a", "", "a: 1\n---\nb: 2"})
    void filesThatLoadOthersOrCannotBeReadAreKeptFromTheCli(String yaml) {
        ComposeModel model = parse(yaml);
        assertFalse(model.nativeCheckAllowed());
        assertFalse(model.diagnostics().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "# comment", "null"})
    void anOverrideFileMayBeEmpty(String yaml) {
        ComposeModel model = ComposeFileParser.parse("compose.override.yaml", yaml, true);
        assertTrue(model.nativeCheckAllowed());
        assertTrue(model.diagnostics().isEmpty());
    }

    @Test
    void syntaxErrorsDoNotQuoteTheFile() {
        assertFalse(parse("services: {s: {environment: {A: \"private}}}").diagnostics().toString().contains("private"));
    }
}
