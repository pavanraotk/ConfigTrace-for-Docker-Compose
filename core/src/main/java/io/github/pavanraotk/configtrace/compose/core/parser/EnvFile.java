package io.github.pavanraotk.configtrace.compose.core.parser;

import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import java.util.List;

/**
 * A parsed environment file.
 *
 * @param reliable false if part of the file could not be understood
 */
public record EnvFile(List<Entry> entries, List<Diagnostic> diagnostics, boolean reliable) {

    /**
     * @param template    value before interpolation; null for a bare name, or if {@code unsupported} is set
     * @param literal     true if the value is single-quoted and must not be interpolated
     * @param unsupported why the value cannot be evaluated, or null
     */
    public record Entry(String name, String template, boolean literal, String unsupported, SourceLocation location) {
        @Override
        public String toString() {
            return name + " " + location;
        }
    }
}
