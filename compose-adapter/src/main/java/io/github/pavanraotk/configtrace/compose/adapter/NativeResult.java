package io.github.pavanraotk.configtrace.compose.adapter;

import java.util.Map;

/**
 * What native Compose reported.
 *
 * @param environments values per service and variable, where a null value means unset; null if Compose failed
 * @param failure      reason for the failure, or null
 */
public record NativeResult(Map<String, Map<String, String>> environments, Failure failure) {

    /**
     * Fixed descriptions used instead of Compose's own messages, which can quote secrets: for example,
     * an unterminated quote in an env file makes Compose print the value.
     */
    public enum Failure {
        UNAVAILABLE("Docker Compose could not be started"),
        TIMED_OUT("Docker Compose did not finish in time"),
        CANCELLED("The Docker Compose check was cancelled"),
        UNREADABLE_OUTPUT("Docker Compose output could not be read"),
        COMPOSE_MISSING("The docker command has no compose plugin"),
        REQUIRED_VARIABLE("Docker Compose reports a missing required variable"),
        ENV_FILE("Docker Compose cannot read an environment file"),
        INTERPOLATION("Docker Compose reports an invalid interpolation expression"),
        INVALID_FILE("Docker Compose reports an invalid Compose file"),
        OTHER("Docker Compose rejected the configuration");

        private final String description;

        Failure(String description) {
            this.description = description;
        }

        public String description() {
            return description;
        }

        static Failure classify(String stderr) {
            if (stderr.contains("is not a docker command") || stderr.contains("unknown shorthand flag")) {
                return COMPOSE_MISSING;
            }
            if (stderr.contains("required variable")) {
                return REQUIRED_VARIABLE;
            }
            if (stderr.contains("env file") || stderr.contains("failed to read")) {
                return ENV_FILE;
            }
            if (stderr.contains("invalid interpolation format")) {
                return INTERPOLATION;
            }
            if (stderr.contains("yaml:") || stderr.contains("validating") || stderr.contains("decoding")) {
                return INVALID_FILE;
            }
            return OTHER;
        }
    }

    static NativeResult failed(Failure failure) {
        return new NativeResult(null, failure);
    }

    /** Omits values so they cannot reach a log by accident. */
    @Override
    public String toString() {
        return failure == null ? "NativeResult " + environments.keySet() : "NativeResult " + failure;
    }
}
