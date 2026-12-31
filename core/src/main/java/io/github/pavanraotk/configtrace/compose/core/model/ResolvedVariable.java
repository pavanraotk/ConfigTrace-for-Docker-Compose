package io.github.pavanraotk.configtrace.compose.core.model;

import java.util.List;

/**
 * A service's final value for one variable, and how it was chosen.
 *
 * @param winner     the declaration that takes effect; null only if Compose reported a variable we did not find
 * @param overridden losing declarations, highest precedence first
 * @param verified   true if native Compose reported the same result
 */
public record ResolvedVariable(
        String name, ValueState state, String value, Declaration winner, List<Declaration> overridden, boolean verified) {

    public ResolvedVariable asVerified() {
        return new ResolvedVariable(name, state, value, winner, overridden, true);
    }

    /** Keeps the declarations for navigation but withdraws the value. */
    public ResolvedVariable asUnknown() {
        return new ResolvedVariable(name, ValueState.UNKNOWN, null, winner, overridden, false);
    }

    /** Omits the value so it cannot reach a log by accident. */
    @Override
    public String toString() {
        return name + " " + state + (verified ? " verified" : "") + " " + winner;
    }
}
