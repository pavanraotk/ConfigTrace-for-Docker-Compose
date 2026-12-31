package io.github.pavanraotk.configtrace.compose.core.model;

import java.util.List;

/**
 * A Compose YAML scalar containing an expression, for example a port mapping.
 *
 * @param yamlPath for example {@code services.api.ports[0]}
 * @param value    evaluated value, or null if it cannot be evaluated
 */
public record InterpolatedField(String yamlPath, SourceLocation location, String value, List<Reference> references) {

    /** Omits the value so it cannot reach a log by accident. */
    @Override
    public String toString() {
        return yamlPath + " " + location;
    }
}
