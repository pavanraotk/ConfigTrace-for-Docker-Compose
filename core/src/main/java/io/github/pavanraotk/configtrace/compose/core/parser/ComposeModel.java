package io.github.pavanraotk.configtrace.compose.core.parser;

import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import java.util.List;

/**
 * Declarations read from one Compose file, before interpolation.
 *
 * @param nativeCheckAllowed false if the file refers to other files the CLI would load, possibly remotely
 */
public record ComposeModel(List<Service> services, List<Diagnostic> diagnostics, boolean nativeCheckAllowed) {

    /**
     * @param environmentComplete false if part of {@code environment} is unsupported
     * @param envFilesComplete    false if part of {@code env_file} is unsupported
     * @param expressions         every scalar in the service that contains a dollar sign
     */
    public record Service(
            String name,
            List<EnvFileReference> envFiles,
            List<Entry> environment,
            List<Expression> expressions,
            boolean environmentComplete,
            boolean envFilesComplete) {}

    public record EnvFileReference(String pathTemplate, boolean required, SourceLocation location) {}

    /**
     * An {@code environment} entry.
     *
     * @param name     variable name; null for a list item, where the name is part of the template
     * @param template value or whole list item; null if only a name was given
     * @param unknown  true if the YAML value is recognised but its text form cannot be predicted
     */
    public record Entry(String name, String template, boolean unknown, SourceLocation location) {
        @Override
        public String toString() {
            return "Entry " + location;
        }
    }

    public record Expression(String yamlPath, String template, SourceLocation location) {
        @Override
        public String toString() {
            return yamlPath + " " + location;
        }
    }
}
