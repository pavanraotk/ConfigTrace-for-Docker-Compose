package io.github.pavanraotk.configtrace.compose.core.resolution;

import java.nio.file.Path;
import java.util.Optional;

/** Supplies file contents, so that the core never touches the file system itself. */
@FunctionalInterface
public interface SourceReader {

    /** Returns the file's text, or empty if it does not exist or cannot be read. */
    Optional<String> read(Path path);
}
