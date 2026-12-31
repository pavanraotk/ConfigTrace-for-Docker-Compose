package io.github.pavanraotk.configtrace.compose.intellij;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/** Reads saved files from disk, which is also what Docker Compose sees. */
final class LocalFiles {

    private static final long MAX_BYTES = 5_000_000;

    private LocalFiles() {}

    static Optional<String> read(Path path) {
        try {
            // Skips devices and pipes, which could block, as well as very large files.
            if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) {
                return Optional.empty();
            }
            return Optional.of(new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
        } catch (IOException | SecurityException e) {
            return Optional.empty();
        }
    }

    /** Finds a command on PATH. Relative PATH entries are skipped, as they could point into the project. */
    static Optional<Path> findExecutable(String name, Map<String, String> environment) {
        String path = environment.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("PATH"))
                .map(Map.Entry::getValue).findFirst().orElse("");
        String fileName = File.separatorChar == '\\' ? name + ".exe" : name;
        for (String folder : path.split(File.pathSeparator)) {
            try {
                Path candidate = Path.of(folder, fileName);
                if (candidate.isAbsolute() && Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return Optional.of(candidate);
                }
            } catch (InvalidPathException e) {
                // Ignore malformed PATH entries.
            }
        }
        return Optional.empty();
    }
}
