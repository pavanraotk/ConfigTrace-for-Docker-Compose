package io.github.pavanraotk.configtrace.compose.core.model;

/**
 * One variable looked up while evaluating an expression.
 *
 * @param source    where the value came from: a file line, or null for the process environment or no value
 * @param sensitive true if this variable has a sensitive name, or its value was built from one that does
 */
public record Reference(String name, Outcome outcome, SourceLocation source, boolean sensitive) {

    public enum Outcome {
        RESOLVED,
        /** The expression's default was used. */
        DEFAULTED,
        /** The expression's alternate ({@code :+}) was used. */
        ALTERNATE,
        /** No value and no default: Compose substitutes an empty string. */
        MISSING,
        REQUIRED_MISSING
    }
}
