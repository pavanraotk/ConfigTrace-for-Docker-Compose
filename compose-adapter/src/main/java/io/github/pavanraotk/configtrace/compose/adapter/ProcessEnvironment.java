package io.github.pavanraotk.configtrace.compose.adapter;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Selects which process variables the analysis may use. */
public final class ProcessEnvironment {

    /** What docker needs to start and to find its compose plugin on macOS, Linux and Windows. */
    private static final Set<String> REQUIRED = Set.of(
            "PATH", "HOME", "DOCKER_CONFIG",
            "USERPROFILE", "SYSTEMROOT", "SYSTEMDRIVE", "PROGRAMFILES", "PROGRAMDATA", "APPDATA", "LOCALAPPDATA");

    private ProcessEnvironment() {}

    /**
     * Returns only the variables docker needs. They remain visible to expressions, for example
     * {@code ${HOME}}, because Compose sees them too.
     */
    public static Map<String, String> requiredOnly(Map<String, String> all) {
        Map<String, String> result = new TreeMap<>();
        all.forEach((name, value) -> {
            // Windows variable names are case-insensitive, for example Path and SystemRoot.
            if (REQUIRED.contains(name.toUpperCase(java.util.Locale.ROOT))) {
                result.put(name, value);
            }
        });
        return result;
    }
}
