package io.github.pavanraotk.configtrace.compose.core.resolution;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The file names Compose looks for when it is run without {@code -f}, in its order of preference. */
public final class ComposeFiles {

    public static final List<String> DEFAULT_NAMES =
            List.of("compose.yaml", "compose.yml", "docker-compose.yml", "docker-compose.yaml");

    private static final List<String> OVERRIDE_NAMES = List.of(
            "compose.override.yml", "compose.override.yaml", "docker-compose.override.yml", "docker-compose.override.yaml");

    private ComposeFiles() {}

    /** Returns the Compose file that would be used in a folder. */
    public static Optional<Path> defaultFile(Path folder, SourceReader reader) {
        return firstExisting(folder, DEFAULT_NAMES, reader);
    }

    /** Returns the override that {@code docker compose up} would merge with the file, if it would pick that file at all. */
    public static Optional<Path> defaultOverride(Path composeFile, SourceReader reader) {
        Path folder = composeFile.getParent();
        return defaultFile(folder, reader).filter(composeFile::equals)
                .flatMap(file -> firstExisting(folder, OVERRIDE_NAMES, reader));
    }

    private static Optional<Path> firstExisting(Path folder, List<String> names, SourceReader reader) {
        return names.stream().map(folder::resolve).filter(path -> reader.read(path).isPresent()).findFirst();
    }
}
