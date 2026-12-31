package io.github.pavanraotk.configtrace.compose.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import io.github.pavanraotk.configtrace.compose.core.parser.EnvFile;
import io.github.pavanraotk.configtrace.compose.core.parser.EnvFileParser;
import org.junit.jupiter.api.Test;

class EnvFileParserTest {

    @Test
    void keepsLineNumbersAcrossMultilineValuesAndWindowsLineEndings() {
        EnvFile file = EnvFileParser.parse("a.env", "\uFEFFA=1\r\n\r\nM=\"x\r\ny\"\r\nB=2");
        assertEquals("[A a.env:1, M a.env:3, B a.env:5]", file.entries().toString());
        assertEquals("x\ny", file.entries().get(1).template());
    }

    @Test
    void stopsAtTheFirstLineComposeWouldReject() {
        EnvFile file = EnvFileParser.parse("a.env", "A=1\nB C=2\nD=3\n");
        assertFalse(file.reliable());
        assertEquals("[A a.env:1]", file.entries().toString());
        assertEquals(2, file.diagnostics().getFirst().location().line());
    }
}
