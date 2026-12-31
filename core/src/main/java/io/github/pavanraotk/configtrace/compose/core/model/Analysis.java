package io.github.pavanraotk.configtrace.compose.core.model;

import java.util.List;
import java.util.SortedMap;

/**
 * @param nativeCheckAllowed false if the file uses constructs, such as include, that must not be handed to the CLI
 */
public record Analysis(
        SortedMap<String, ServiceEnvironment> services, List<Diagnostic> diagnostics, boolean nativeCheckAllowed) {}
