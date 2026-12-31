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
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Works out each service's environment and why every value won.
 *
 * <p>Two layers stay separate throughout. Interpolation inputs (process environment, then --env-file or
 * .env) feed expressions in Compose YAML. Service environment (env_file, then environment) is what the
 * container receives. A value crosses between them only through an expression or a bare variable name.
 */
public final class EnvironmentResolver {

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
        List<ComposeModel> models = new ArrayList<>();
        for (Path file : context.composeFiles()) {
            Optional<String> content = reader.read(file);
            if (content.isEmpty()) {
                diagnostics.add(Diagnostic.error(
                        Code.MISSING_FILE, "Compose file cannot be read", new SourceLocation(file.toString(), 1)));
                return new Analysis(services, diagnostics, false);
            }
            models.add(ComposeFileParser.parse(file.toString(), content.get(), !models.isEmpty()));
        }
        if (context.composeFiles().size() == 1) {
            Path file = context.composeFiles().getFirst();
            ComposeFiles.defaultOverride(file, reader).ifPresent(override -> diagnostics.add(Diagnostic.warning(
                    Code.UNSUPPORTED, override.getFileName() + " is not included; 'docker compose up' without -f would merge it",
                    new SourceLocation(file.toString(), 1))));
        }
        loadInterpolationInputs();
        models.forEach(model -> diagnostics.addAll(model.diagnostics()));
        for (ComposeModel.Service service : merge(models)) {
            services.put(service.name(), new ServiceResolver(service).resolve());
        }
        return new Analysis(services, diagnostics, models.stream().allMatch(ComposeModel::nativeCheckAllowed));
    }

    /**
     * Combines each service's declarations in file order. The environment is merged by variable name and
     * env_file lists are appended, so keeping every declaration in order is enough for the last to win.
     */
    private static Collection<ComposeModel.Service> merge(List<ComposeModel> models) {
        Map<String, ComposeModel.Service> merged = new LinkedHashMap<>();
        for (ComposeModel model : models) {
            for (ComposeModel.Service service : model.services()) {
                merged.merge(service.name(), service, (earlier, later) -> new ComposeModel.Service(
                        later.name(),
                        concat(earlier.envFiles(), later.envFiles()),
                        concat(earlier.environment(), later.environment()),
                        concat(earlier.expressions(), later.expressions()),
                        earlier.environmentComplete() && later.environmentComplete(),
                        earlier.envFilesComplete() && later.envFilesComplete()));
            }
        }
        return merged.values();
    }

    private static <T> List<T> concat(List<T> first, List<T> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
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
                Lookup lookup = context.rules() == ComposeRules.CURRENT
                        ? name -> first(process(name), own.get(name), interpolation.get(name))
                        : name -> first(process(name), interpolation.get(name), own.get(name));
                Declaration declaration = declare(entry, lookup, lookup);
                if (declaration != null) {
                    own.put(entry.name(), binding(declaration));
                }
            }
            interpolation.putAll(own);
        }
    }

    private static Binding binding(Declaration declaration) {
        return new Binding(declaration.value(), declaration.location(), declaration.usesSensitive());
    }

    private Binding process(String name) {
        String value = context.processEnvironment().get(name);
        return value == null ? null : new Binding(value, null, false);
    }

    private Binding interpolationInput(String name) {
        Binding binding = first(process(name), interpolation.get(name));
        // An unreadable input may have defined it: say "unknown", not "missing".
        return binding == null && !interpolationComplete ? new Binding(null, null, false) : binding;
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
    private Declaration declare(EnvFile.Entry entry, Lookup lookup, Lookup bareNameLookup) {
        if (entry.unsupported() != null) {
            return unknown(Layer.ENV_FILE, entry.location(), List.of());
        }
        if (entry.template() == null) {
            Declaration inherited = inherit(Layer.ENV_FILE, entry.name(), entry.location(), bareNameLookup);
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
        List<Reference> references = List.of(Interpolator.reference(name, Outcome.RESOLVED, binding));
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
            service.environment().forEach(this::addInline);
            Map<String, List<Declaration>> inline = new LinkedHashMap<>(declarations);
            declarations.clear();
            distinctEnvFiles().forEach((path, reference) -> loadEnvFile(path, reference, inline));
            List<InterpolatedField> fields = evaluateFields(); // Needs env_file names, for gap detection.
            inline.forEach((name, all) -> all.forEach(declaration -> add(name, declaration)));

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

        /** Compose loads a repeated path once: at its first position, with its last options. */
        private Map<String, ComposeModel.EnvFileReference> distinctEnvFiles() {
            Map<String, ComposeModel.EnvFileReference> distinct = new LinkedHashMap<>();
            for (ComposeModel.EnvFileReference reference : service.envFiles()) {
                Interpolator.Result path = Interpolator.evaluate(
                        reference.pathTemplate(), EnvironmentResolver.this::interpolationInput);
                if (path.error() == null && toPath(path.value()) != null) {
                    // Compared as written: Compose treats a.env and ./a.env as different entries.
                    distinct.put(path.value(), reference);
                } else {
                    envFilesComplete = false;
                    diagnostics.add(Diagnostic.error(
                            Code.UNSUPPORTED, "env_file path cannot be determined", reference.location()));
                }
            }
            return distinct;
        }

        private void loadEnvFile(
                String writtenPath, ComposeModel.EnvFileReference reference, Map<String, List<Declaration>> inline) {
            Path path = toPath(writtenPath);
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
            declarations.keySet().forEach(name -> earlierFiles.put(name, latest(declarations, name)));
            Map<String, Binding> own = new HashMap<>();
            for (EnvFile.Entry entry : file.entries()) {
                Binding unreadable = interpolationComplete ? null : new Binding(null, null, false);
                Declaration declaration;
                if (context.rules() == ComposeRules.BEFORE_2_35) {
                    Lookup lookup = name -> first(
                            earlierFiles.get(name), process(name), interpolation.get(name), own.get(name), unreadable);
                    declaration = declare(entry, lookup, lookup);
                } else {
                    // An unreadable input would outrank everything after it, so nothing later can be trusted.
                    Lookup inputs = name -> first(process(name), interpolation.get(name), unreadable, latest(inline, name));
                    declaration = declare(entry, name -> first(inputs.find(name), latest(declarations, name)), inputs);
                }
                if (declaration != null) {
                    own.put(entry.name(), binding(declaration));
                    add(entry.name(), declaration);
                }
            }
        }

        private static Binding latest(Map<String, List<Declaration>> from, String name) {
            Declaration last = from.containsKey(name) ? from.get(name).getLast() : null;
            return last == null || last.state() == ValueState.UNSET ? null : binding(last);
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
