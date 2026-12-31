package io.github.pavanraotk.configtrace.compose.core.resolution;

import io.github.pavanraotk.configtrace.compose.core.interpolation.Interpolator;
import io.github.pavanraotk.configtrace.compose.core.interpolation.Interpolator.Binding;
import io.github.pavanraotk.configtrace.compose.core.interpolation.Interpolator.Lookup;
import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.model.Declaration;
import io.github.pavanraotk.configtrace.compose.core.model.Declaration.Layer;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic.Code;
import io.github.pavanraotk.configtrace.compose.core.model.InterpolatedField;
import io.github.pavanraotk.configtrace.compose.core.model.Reference;
import io.github.pavanraotk.configtrace.compose.core.model.Reference.Outcome;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.ServiceEnvironment;
import io.github.pavanraotk.configtrace.compose.core.model.SourceLocation;
import io.github.pavanraotk.configtrace.compose.core.model.ValueState;
import io.github.pavanraotk.configtrace.compose.core.parser.ComposeFileParser;
import io.github.pavanraotk.configtrace.compose.core.parser.ComposeModel;
import io.github.pavanraotk.configtrace.compose.core.parser.EnvFile;
import io.github.pavanraotk.configtrace.compose.core.parser.EnvFileParser;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Works out each service's environment and why every value won.
 *
 * <p>Two layers stay separate throughout. Interpolation inputs (process environment, then --env-file or
 * .env) feed expressions in Compose YAML. Service environment (env_file, then environment) is what the
 * container receives. A value crosses between them only through an expression or a bare variable name.
 */
public final class EnvironmentResolver {

    private static final List<String> OVERRIDE_FILES = List.of(
            "compose.override.yaml", "compose.override.yml",
            "docker-compose.override.yaml", "docker-compose.override.yml");

    private final ResolutionContext context;
    private final SourceReader reader;
    private final List<Diagnostic> diagnostics = new ArrayList<>();
    private final Map<String, Binding> interpolation = new HashMap<>();
    private boolean interpolationComplete = true;

    private EnvironmentResolver(ResolutionContext context, SourceReader reader) {
        this.context = context;
        this.reader = reader;
    }

    public static Analysis resolve(ResolutionContext context, SourceReader reader) {
        return new EnvironmentResolver(context, reader).resolve();
    }

    private Analysis resolve() {
        TreeMap<String, ServiceEnvironment> services = new TreeMap<>();
        String composePath = context.composeFile().toString();
        Optional<String> content = reader.read(context.composeFile());
        if (content.isEmpty()) {
            diagnostics.add(Diagnostic.error(Code.MISSING_FILE, "Compose file cannot be read", new SourceLocation(composePath, 1)));
            return new Analysis(services, diagnostics, false);
        }
        for (String name : OVERRIDE_FILES) {
            if (reader.read(context.projectDirectory().resolve(name)).isPresent()) {
                diagnostics.add(Diagnostic.warning(Code.UNSUPPORTED,
                        name + " is not analysed; 'docker compose up' without -f would merge it", new SourceLocation(composePath, 1)));
            }
        }
        loadInterpolationInputs();
        ComposeModel model = ComposeFileParser.parse(composePath, content.get());
        diagnostics.addAll(model.diagnostics());
        for (ComposeModel.Service service : model.services()) {
            services.put(service.name(), new ServiceResolver(service).resolve());
        }
        return new Analysis(services, diagnostics, model.nativeCheckAllowed());
    }

    // Layer 1: interpolation inputs

    private void loadInterpolationInputs() {
        boolean explicit = !context.interpolationFiles().isEmpty();
        List<Path> files = explicit ? context.interpolationFiles() : List.of(context.projectDirectory().resolve(".env"));
        for (Path path : files) {
            Optional<String> content = reader.read(path);
            if (content.isEmpty()) {
                if (explicit) {
                    interpolationComplete = false;
                    diagnostics.add(Diagnostic.error(Code.MISSING_FILE, "Interpolation environment file cannot be read",
                            new SourceLocation(path.toString(), 1)));
                }
                continue;
            }
            EnvFile file = EnvFileParser.parse(path.toString(), content.get());
            diagnostics.addAll(file.diagnostics());
            interpolationComplete &= file.reliable();
            Map<String, Binding> own = new HashMap<>();
            for (EnvFile.Entry entry : file.entries()) {
                // Expressions in the file see the process, then earlier files, then earlier lines.
                Lookup lookup = name -> first(process(name), interpolation.get(name), own.get(name));
                Declaration declaration = declare(entry, lookup);
                if (declaration != null) {
                    own.put(entry.name(), new Binding(declaration.value(), entry.location()));
                }
            }
            interpolation.putAll(own);
        }
    }

    private Binding process(String name) {
        String value = context.processEnvironment().get(name);
        return value == null ? null : new Binding(value, null);
    }

    private Binding interpolationInput(String name) {
        Binding binding = first(process(name), interpolation.get(name));
        // An unreadable input may have defined it: say "unknown", not "missing".
        return binding == null && !interpolationComplete ? new Binding(null, null) : binding;
    }

    private static Binding first(Binding... candidates) {
        for (Binding candidate : candidates) {
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    /** Evaluates an env-file line. Returns null for a bare name that nothing supplies, which Compose ignores. */
    private Declaration declare(EnvFile.Entry entry, Lookup lookup) {
        if (entry.unsupported() != null) {
            return unknown(Layer.ENV_FILE, entry.location(), List.of());
        }
        if (entry.template() == null) {
            Declaration inherited = inherit(Layer.ENV_FILE, entry.name(), entry.location(), lookup);
            return inherited.state() == ValueState.UNSET ? null : inherited;
        }
        if (entry.literal()) {
            return known(Layer.ENV_FILE, entry.location(), entry.template(), List.of());
        }
        return evaluate(Layer.ENV_FILE, entry.name(), entry.template(), entry.location(), lookup);
    }

    private Declaration evaluate(Layer layer, String name, String template, SourceLocation location, Lookup lookup) {
        Interpolator.Result result = Interpolator.evaluate(template, lookup);
        if (result.error() != null) {
            report(result, name, location);
            return unknown(layer, location, result.references());
        }
        return known(layer, location, result.value(), result.references());
    }

    private void report(Interpolator.Result result, String subject, SourceLocation location) {
        boolean required = result.references().stream().anyMatch(r -> r.outcome() == Outcome.REQUIRED_MISSING);
        diagnostics.add(Diagnostic.error(
                required ? Code.REQUIRED_VARIABLE_MISSING : Code.UNSUPPORTED, result.error() + " (" + subject + ")", location));
    }

    private static Declaration inherit(Layer layer, String name, SourceLocation location, Lookup lookup) {
        Binding binding = lookup.find(name);
        if (binding == null) {
            return new Declaration(layer, location, ValueState.UNSET, null, List.of());
        }
        List<Reference> references = List.of(new Reference(name, Outcome.RESOLVED, binding.source()));
        return binding.value() == null
                ? unknown(layer, location, references)
                : known(layer, location, binding.value(), references);
    }

    private static Declaration known(Layer layer, SourceLocation location, String value, List<Reference> references) {
        return new Declaration(layer, location, value.isEmpty() ? ValueState.EMPTY : ValueState.VALUE, value, references);
    }

    private static Declaration unknown(Layer layer, SourceLocation location, List<Reference> references) {
        return new Declaration(layer, location, ValueState.UNKNOWN, null, references);
    }

    // Layer 2: service environment

    private final class ServiceResolver {
        private final ComposeModel.Service service;
        /** Declarations per variable, lowest precedence first. */
        private final Map<String, List<Declaration>> declarations = new LinkedHashMap<>();
        private boolean envFilesComplete;
        private boolean environmentComplete;

        ServiceResolver(ComposeModel.Service service) {
            this.service = service;
            this.envFilesComplete = service.envFilesComplete();
            this.environmentComplete = service.environmentComplete();
        }

        ServiceEnvironment resolve() {
            service.envFiles().forEach(this::loadEnvFile);
            List<InterpolatedField> fields = evaluateFields(); // Needs env_file names, for gap detection.
            service.environment().forEach(this::addInline);

            TreeMap<String, ResolvedVariable> variables = new TreeMap<>();
            declarations.forEach((name, all) -> variables.put(name, choose(name, all)));
            return new ServiceEnvironment(
                    service.name(), variables, envFilesComplete && environmentComplete, fields);
        }

        private ResolvedVariable choose(String name, List<Declaration> all) {
            Declaration winner = all.getLast();
            List<Declaration> overridden = new ArrayList<>(all.subList(0, all.size() - 1));
            Collections.reverse(overridden);
            // Something unread could outrank this declaration.
            boolean certain = environmentComplete && (winner.layer() == Layer.ENVIRONMENT || envFilesComplete);
            return new ResolvedVariable(name, certain ? winner.state() : ValueState.UNKNOWN,
                    certain ? winner.value() : null, winner, List.copyOf(overridden), false);
        }

        private void loadEnvFile(ComposeModel.EnvFileReference reference) {
            Interpolator.Result pathResult = Interpolator.evaluate(reference.pathTemplate(), EnvironmentResolver.this::interpolationInput);
            Path path = pathResult.error() == null ? toPath(pathResult.value()) : null;
            if (path == null) {
                envFilesComplete = false;
                diagnostics.add(Diagnostic.error(Code.UNSUPPORTED, "env_file path cannot be determined", reference.location()));
                return;
            }
            Optional<String> content = reader.read(path);
            if (content.isEmpty()) {
                if (reference.required()) {
                    envFilesComplete = false;
                    diagnostics.add(Diagnostic.error(Code.MISSING_FILE,
                            "Required env_file cannot be read (service " + service.name() + ")", reference.location()));
                } else {
                    diagnostics.add(Diagnostic.info(Code.MISSING_FILE,
                            "Optional env_file not found (service " + service.name() + ")", reference.location()));
                }
                return;
            }
            EnvFile file = EnvFileParser.parse(path.toString(), content.get());
            file.diagnostics().stream().filter(d -> !diagnostics.contains(d)).forEach(diagnostics::add);
            envFilesComplete &= file.reliable();

            Map<String, Binding> earlierFiles = new HashMap<>();
            declarations.forEach((name, all) ->
                    earlierFiles.put(name, new Binding(all.getLast().value(), all.getLast().location())));
            Map<String, Binding> own = new HashMap<>();
            for (EnvFile.Entry entry : file.entries()) {
                // Observed in Compose 2.34: earlier env_files, then interpolation inputs, then earlier lines.
                Lookup lookup = name -> first(earlierFiles.get(name),
                        first(process(name), interpolation.get(name)),
                        own.get(name),
                        interpolationComplete ? null : new Binding(null, null));
                Declaration declaration = declare(entry, lookup);
                if (declaration != null) {
                    own.put(entry.name(), new Binding(declaration.value(), entry.location()));
                    add(entry.name(), declaration);
                }
            }
        }

        private Path toPath(String value) {
            if (value.isEmpty() || value.startsWith("~")) {
                return null;
            }
            try {
                return context.projectDirectory().resolve(value).normalize();
            } catch (InvalidPathException e) {
                return null;
            }
        }

        private void addInline(ComposeModel.Entry entry) {
            Lookup lookup = EnvironmentResolver.this::interpolationInput;
            SourceLocation location = entry.location();
            if (entry.unknown()) {
                add(entry.name(), unknown(Layer.ENVIRONMENT, location, List.of()));
                return;
            }
            if (entry.name() != null) {
                // Evaluation problems were already reported by evaluateFields().
                add(entry.name(), entry.template() == null
                        ? inherit(Layer.ENVIRONMENT, entry.name(), location, lookup)
                        : quietly(entry.template(), location, lookup));
                return;
            }
            // List form: Compose interpolates the whole item, then splits it at the first "=".
            Interpolator.Result item = Interpolator.evaluate(entry.template(), lookup);
            String text = item.error() == null ? item.value() : entry.template();
            int separator = text.indexOf('=');
            String name = separator < 0 ? text : text.substring(0, separator);
            if (name.isEmpty() || !name.equals(name.stripTrailing()) || name.contains("$")) {
                environmentComplete = false;
                diagnostics.add(Diagnostic.error(Code.INVALID_SYNTAX, "Invalid environment list item", location));
            } else if (item.error() != null) {
                add(name, unknown(Layer.ENVIRONMENT, location, item.references()));
            } else if (separator < 0) {
                add(name, inherit(Layer.ENVIRONMENT, name, location, lookup));
            } else {
                add(name, known(Layer.ENVIRONMENT, location, text.substring(separator + 1), item.references()));
            }
        }

        private Declaration quietly(String template, SourceLocation location, Lookup lookup) {
            Interpolator.Result result = Interpolator.evaluate(template, lookup);
            return result.error() != null
                    ? unknown(Layer.ENVIRONMENT, location, result.references())
                    : known(Layer.ENVIRONMENT, location, result.value(), result.references());
        }

        private void add(String name, Declaration declaration) {
            declarations.computeIfAbsent(name, n -> new ArrayList<>()).add(declaration);
        }

        private List<InterpolatedField> evaluateFields() {
            List<InterpolatedField> fields = new ArrayList<>();
            for (ComposeModel.Expression expression : service.expressions()) {
                Interpolator.Result result = Interpolator.evaluate(expression.template(), EnvironmentResolver.this::interpolationInput);
                fields.add(new InterpolatedField(
                        expression.yamlPath(), expression.location(), result.value(), result.references()));
                if (result.error() != null) {
                    report(result, expression.yamlPath(), expression.location());
                }
                result.references().stream().distinct().forEach(r -> explainMissing(r, expression));
            }
            return fields;
        }

        private void explainMissing(Reference reference, ComposeModel.Expression expression) {
            if (interpolationInput(reference.name()) != null) {
                return;
            }
            List<Declaration> injected = declarations.get(reference.name());
            if (injected != null) {
                diagnostics.add(Diagnostic.warning(Code.INTERPOLATION_GAP,
                        reference.name() + " is defined in " + injected.getLast().location()
                                + " for the container, but env_file variables are not available to Compose YAML ("
                                + expression.yamlPath() + ")",
                        expression.location()));
            } else if (reference.outcome() == Outcome.MISSING) {
                diagnostics.add(Diagnostic.warning(Code.MISSING_VARIABLE,
                        reference.name() + " is not set; Compose substitutes an empty string (" + expression.yamlPath() + ")",
                        expression.location()));
            }
        }
    }
}
