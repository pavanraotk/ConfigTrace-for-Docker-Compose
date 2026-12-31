package io.github.pavanraotk.configtrace.compose.core.model;

/**
 * Where something is declared.
 *
 * @param path path as supplied by the caller
 * @param line 1-based line number
 */
public record SourceLocation(String path, int line) {

    @Override
    public String toString() {
        return path.substring(path.replace('\\', '/').lastIndexOf('/') + 1) + ":" + line;
    }
}
