package io.github.pavanraotk.configtrace.compose.core.resolution;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The invocation being explained. The same context is given to the resolver and to native Compose.
 *
 * @param composeFiles       Compose files in merge order, later ones overriding earlier ones; the folder of the
 *                           first is the project directory, which relative paths in every file start from
 * @param interpolationFiles explicit {@code --env-file} paths, in order; empty means the project's .env, if any
 * @param processEnvironment process variables to simulate; {@code COMPOSE_*} settings are removed so that
 *                           they cannot silently change which files or profiles are used
 * @param rules              lookup rules of the Compose version being explained
 */
public record ResolutionContext(
        List<Path> composeFiles, List<Path> interpolationFiles, Map<String, String> processEnvironment, ComposeRules rules) {

    public ResolutionContext {
        if (composeFiles.isEmpty()) {
            throw new IllegalArgumentException("At least one Compose file is required");
        }
        composeFiles = composeFiles.stream().map(p -> p.toAbsolutePath().normalize()).toList();
        interpolationFiles = interpolationFiles.stream().map(p -> p.toAbsolutePath().normalize()).toList();
        processEnvironment = processEnvironment.entrySet().stream()
                .filter(e -> !e.getKey().startsWith("COMPOSE_"))
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Uses the rules of current Compose releases. */
    public ResolutionContext(List<Path> composeFiles, List<Path> interpolationFiles, Map<String, String> processEnvironment) {
        this(composeFiles, interpolationFiles, processEnvironment, ComposeRules.CURRENT);
    }

    public ResolutionContext withRules(ComposeRules newRules) {
        return new ResolutionContext(composeFiles, interpolationFiles, processEnvironment, newRules);
    }

    public Path projectDirectory() {
        return composeFiles.getFirst().getParent();
    }

    /** Omits the environment so it cannot reach a log by accident. */
    @Override
    public String toString() {
        return "ResolutionContext " + composeFiles;
    }
}
