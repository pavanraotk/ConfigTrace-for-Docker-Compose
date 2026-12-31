package io.github.pavanraotk.configtrace.compose.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.parser.EnvFile;
import io.github.pavanraotk.configtrace.compose.core.parser.EnvFileParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class EnvFileParserTest {

    private static EnvFile.Entry only(String line) {
        EnvFile file = EnvFileParser.parse("a.env", line);
        assertTrue(file.reliable());
        assertEquals(1, file.entries().size());
        return file.entries().getFirst();
    }

    @Test
    void keepsLineNumbersAcrossMultilineValuesAndWindowsLineEndings() {
        EnvFile file = EnvFileParser.parse("a.env", "\uFEFFA=1\r\n\r\nM=\"x\r\ny\"\r\nB=2");
        assertEquals("[A a.env:1, M a.env:3, B a.env:5]", file.entries().toString());
        assertEquals("x\ny", file.entries().get(1).template());
    }

    @ParameterizedTest
    @CsvSource(quoteCharacter = '`', value = {
        "A=1, 1",
        "export A=1, 1",
        "A = 1, 1",
        "A: 1, 1",
        "A=, ``",
        "A=a b  c, a b  c",
        "A=a#b, a#b",
        "A=a # comment, a",
        "A=\"a # b\" # comment, a # b",
        "A='a # b', a # b",
        "A=\"\", ``",
        "A=b=c, b=c",
        "A=x\\ny, x\\ny",
        "A='x\\ny', x\\ny",
        "A=\"q\\\"q\", q\"q",
        "A=\"\\$X\", $$X",
    })
    void readsValues(String line, String expected) {
        assertEquals("A", only(line).name());
        assertEquals(expected, only(line).template());
    }

    @Test
    void onlySingleQuotedValuesAreLiteral() {
        assertTrue(only("A='${B}'").literal());
        assertFalse(only("A=\"${B}\"").literal());
        assertFalse(only("A=${B}").literal());
    }

    @Test
    void bareNameHasNoValue() {
        assertNull(only("A").template());
        assertNull(only("A").unsupported());
    }

    @ParameterizedTest
    @ValueSource(strings = {"A=\"a\\qb\"", "A=#x", "A=\\$X"})
    void ambiguousValuesAreReportedNotGuessed(String line) {
        assertNotNull(only(line).unsupported());
        assertNull(only(line).template());
    }

    @ParameterizedTest
    @ValueSource(strings = {"B C=2", "=2", "S=\"private", "S='private"})
    void stopsAtTheFirstLineComposeWouldReject(String invalid) {
        EnvFile file = EnvFileParser.parse("a.env", "A=1\n" + invalid + "\nD=3\n");
        assertFalse(file.reliable());
        assertEquals("[A a.env:1]", file.entries().toString());
        Diagnostic diagnostic = file.diagnostics().getFirst();
        assertEquals(2, diagnostic.location().line());
        assertFalse(diagnostic.toString().contains("private"));
    }
}
