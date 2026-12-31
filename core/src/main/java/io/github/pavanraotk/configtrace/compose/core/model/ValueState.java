package io.github.pavanraotk.configtrace.compose.core.model;

/** What is known about a declared variable. A variable with no declaration is absent and has no state. */
public enum ValueState {
    VALUE,
    /** Set to the empty string. */
    EMPTY,
    /** Declared by name only and nothing supplies a value, so Compose does not set it. */
    UNSET,
    /** Cannot be determined within the supported scope. */
    UNKNOWN
}
