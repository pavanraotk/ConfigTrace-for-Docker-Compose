package io.github.pavanraotk.configtrace.compose.intellij;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import java.nio.file.Path;
import org.jetbrains.annotations.Nullable;

/** Per-project choices, kept in the local workspace file. Holds only a path and switches, never variable values. */
final class TraceSettings {

    private static final String PREFIX = "io.github.pavanraotk.configtrace.compose.";
    private static final String FILE = PREFIX + "file";
    private static final String OVERRIDE = PREFIX + "includeOverride";
    private static final String IDE_ENVIRONMENT = PREFIX + "useIdeEnvironment";
    private static final String GROUPED = PREFIX + "groupByPrefix";

    private final PropertiesComponent properties;

    TraceSettings(Project project) {
        properties = PropertiesComponent.getInstance(project);
    }

    @Nullable Path composeFile() {
        String value = properties.getValue(FILE);
        return value == null ? null : Path.of(value);
    }

    void setComposeFile(Path file) {
        properties.setValue(FILE, file.toString());
    }

    boolean includeOverride() {
        return properties.getBoolean(OVERRIDE, true);
    }

    void setIncludeOverride(boolean include) {
        properties.setValue(OVERRIDE, include, true);
    }

    /** Off unless the user opts in: the IDE's variables can differ from those in a terminal. */
    boolean useIdeEnvironment() {
        return properties.getBoolean(IDE_ENVIRONMENT, false);
    }

    void setUseIdeEnvironment(boolean use) {
        properties.setValue(IDE_ENVIRONMENT, use, false);
    }

    boolean grouped() {
        return properties.getBoolean(GROUPED, false);
    }

    void setGrouped(boolean grouped) {
        properties.setValue(GROUPED, grouped, false);
    }
}
