package io.github.pavanraotk.configtrace.compose.core.model;

import java.util.List;

/**
 * One place that declares a variable for a service.
 *
 * @param value      evaluated value; null when UNSET or UNKNOWN
 * @param references variables looked up to produce the value
 */
public record Declaration(
        Layer layer, SourceLocation location, ValueState state, String value, List<Reference> references) {

    /** Service environment layers, lowest precedence first. */
    public enum Layer {
        ENV_FILE,
        ENVIRONMENT
    }

    public boolean defaulted() {
        return references.stream().anyMatch(r -> r.outcome() == Reference.Outcome.DEFAULTED);
    }

    /** Omits the value so it cannot reach a log by accident. */
    @Override
    public String toString() {
        return layer + " " + location + " " + state;
    }
}
