package io.github.pavanraotk.configtrace.compose.core.model;

import java.util.List;
import java.util.SortedMap;

/**
 * The Compose-defined environment of one service.
 *
 * @param complete false if some declarations could not be read, so a missing variable may not really be absent
 * @param fields   evaluated expressions anywhere in the service definition
 */
public record ServiceEnvironment(
        String name, SortedMap<String, ResolvedVariable> variables, boolean complete, List<InterpolatedField> fields) {}
