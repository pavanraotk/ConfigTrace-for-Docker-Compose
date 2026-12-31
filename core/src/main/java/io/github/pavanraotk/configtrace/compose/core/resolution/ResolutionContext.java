package io.github.pavanraotk.configtrace.compose.core.resolution;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The invocation being explained. The same context is given to the resolver and to native Compose.
 *
 * @param composeFile        absolute path of the single Compose file; its folder is the project directory
 * @param interpolationFiles explicit {@code --env-file} paths, in order; empty means the project's .env, if any
 * @param processEnvironment process variables to simulate; {@code COMPOSE_*} settings are removed so that
 *                           they cannot silently change which files or profiles are used
 */
public record ResolutionContext(Path composeFile, List<Path> interpolationFiles, Map<String, String> processEnvironment) {

    public ResolutionContext {
        composeFile = composeFile.toAbsolutePath().normalize();
        interpolationFiles = interpolationFiles.stream().map(p -> p.toAbsolutePath().normalize()).toList();
        processEnvironment = processEnvironment.entrySet().stream()
                .filter(e -> !e.getKey().startsWith("COMPOSE_"))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public Path projectDirectory() {
        return composeFile.getParent();
    }

    /** Omits the environment so it cannot reach a log by accident. */
    @Override
    public String toString() {
        return "ResolutionContext " + composeFile;
    }
}
