package io.github.pavanraotk.configtrace.compose.adapter;

import java.util.HashMap;
import java.util.Map;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;

/** Reads service environments from {@code docker compose config --format json}. */
final class NativeConfigParser {

    private NativeConfigParser() {}

    static NativeResult parse(String json) {
        Object root;
        try {
            root = new Load(LoadSettings.builder().setCodePointLimit(Integer.MAX_VALUE).build()).loadFromString(json);
        } catch (YamlEngineException e) {
            return NativeResult.failed(NativeResult.Failure.UNREADABLE_OUTPUT);
        }
        if (!(root instanceof Map<?, ?> map) || !(map.get("services") instanceof Map<?, ?> services)) {
            return NativeResult.failed(NativeResult.Failure.UNREADABLE_OUTPUT);
        }
        Map<String, Map<String, String>> result = new HashMap<>();
        for (Map.Entry<?, ?> service : services.entrySet()) {
            Map<String, String> environment = new HashMap<>();
            if (service.getValue() instanceof Map<?, ?> definition && definition.get("environment") instanceof Map<?, ?> variables) {
                for (Map.Entry<?, ?> variable : variables.entrySet()) {
                    // The output is itself a valid Compose file, so Compose doubles every literal dollar sign.
                    environment.put(String.valueOf(variable.getKey()),
                            variable.getValue() == null ? null : String.valueOf(variable.getValue()).replace("$$", "$"));
                }
            }
            result.put(String.valueOf(service.getKey()), environment);
        }
        return new NativeResult(result, null);
    }
}
