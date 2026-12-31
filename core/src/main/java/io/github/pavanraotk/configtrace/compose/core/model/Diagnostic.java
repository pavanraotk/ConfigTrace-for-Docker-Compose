package io.github.pavanraotk.configtrace.compose.core.model;

/**
 * A problem or analysis limitation. Messages must never contain variable values.
 *
 * @param location affected line, or null if not specific to one
 */
public record Diagnostic(Severity severity, Code code, String message, SourceLocation location) {

    public enum Severity {
        INFO,
        WARNING,
        ERROR
    }

    public enum Code {
        INVALID_SYNTAX,
        MISSING_FILE,
        MISSING_VARIABLE,
        REQUIRED_VARIABLE_MISSING,
        /** Referenced in Compose YAML, but defined only in a service env_file, which YAML cannot see. */
        INTERPOLATION_GAP,
        UNSUPPORTED,
        /** Compose failed, was unavailable or was deliberately not run. */
        NOT_VERIFIED,
        NATIVE_MISMATCH
    }

    public static Diagnostic info(Code code, String message, SourceLocation location) {
        return new Diagnostic(Severity.INFO, code, message, location);
    }

    public static Diagnostic warning(Code code, String message, SourceLocation location) {
        return new Diagnostic(Severity.WARNING, code, message, location);
    }

    public static Diagnostic error(Code code, String message, SourceLocation location) {
        return new Diagnostic(Severity.ERROR, code, message, location);
    }
}
