package io.github.pavanraotk.configtrace.compose.adapter;

import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic;
import io.github.pavanraotk.configtrace.compose.core.model.Diagnostic.Code;
import io.github.pavanraotk.configtrace.compose.core.model.ResolvedVariable;
import io.github.pavanraotk.configtrace.compose.core.model.ServiceEnvironment;
import io.github.pavanraotk.configtrace.compose.core.model.ValueState;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

/** Marks values verified only where native Compose agrees, and withdraws those where it does not. */
public final class NativeVerifier {

    private NativeVerifier() {}

    /** Runs Compose if the analysed file permits it, then reconciles the two results. */
    public static Analysis verify(Analysis analysis, ResolutionContext context, ComposeCli cli, BooleanSupplier cancelled) {
        if (!analysis.nativeCheckAllowed()) {
            return withDiagnostic(analysis, Diagnostic.warning(Code.NOT_VERIFIED,
                    "Docker Compose was not run, because the file could load other files or cannot be parsed", null));
        }
        return reconcile(analysis, cli.config(context, cancelled));
    }

    /** Returns the analysis with an explanation of why nothing in it is verified. */
    public static Analysis notVerified(Analysis analysis, String reason) {
        return withDiagnostic(analysis, Diagnostic.warning(Code.NOT_VERIFIED, "Not verified: " + reason, null));
    }

    static Analysis reconcile(Analysis analysis, NativeResult nativeResult) {
        if (nativeResult.failure() != null) {
            return notVerified(analysis, nativeResult.failure().description());
        }
        List<Diagnostic> diagnostics = new ArrayList<>(analysis.diagnostics());
        TreeMap<String, ServiceEnvironment> services = new TreeMap<>();
        analysis.services().forEach((name, service) -> {
            Map<String, String> expected = nativeResult.environments().get(name);
            if (expected == null) {
                diagnostics.add(Diagnostic.info(Code.NOT_VERIFIED,
                        "Service " + name + " is not in the Docker Compose result, for example because its profile is inactive", null));
                services.put(name, service);
            } else {
                services.put(name, reconcile(service, expected, diagnostics));
            }
        });
        for (String name : nativeResult.environments().keySet()) {
            if (!services.containsKey(name)) {
                diagnostics.add(Diagnostic.warning(Code.NATIVE_MISMATCH,
                        "Docker Compose reports a service that was not found: " + name, null));
            }
        }
        return new Analysis(services, diagnostics, analysis.nativeCheckAllowed());
    }

    private static ServiceEnvironment reconcile(
            ServiceEnvironment service, Map<String, String> expected, List<Diagnostic> diagnostics) {
        TreeMap<String, ResolvedVariable> variables = new TreeMap<>();
        service.variables().forEach((name, variable) -> {
            if (variable.state() == ValueState.UNKNOWN) {
                variables.put(name, variable);
            } else if (expected.containsKey(name) && Objects.equals(expected.get(name), variable.value())) {
                variables.put(name, variable.asVerified());
            } else {
                variables.put(name, variable.asUnknown());
                diagnostics.add(Diagnostic.error(Code.NATIVE_MISMATCH,
                        "Docker Compose disagrees about " + name + " (service " + service.name() + ")",
                        variable.winner().location()));
            }
        });
        for (String name : expected.keySet()) {
            if (!variables.containsKey(name)) {
                variables.put(name, new ResolvedVariable(name, ValueState.UNKNOWN, null, null, List.of(), false));
                if (service.complete()) {
                    diagnostics.add(Diagnostic.error(Code.NATIVE_MISMATCH,
                            "Docker Compose reports " + name + ", but no declaration was found (service " + service.name() + ")", null));
                }
            }
        }
        return new ServiceEnvironment(service.name(), variables, service.complete(), service.fields());
    }

    private static Analysis withDiagnostic(Analysis analysis, Diagnostic diagnostic) {
        List<Diagnostic> diagnostics = new ArrayList<>(analysis.diagnostics());
        diagnostics.add(diagnostic);
        return new Analysis(analysis.services(), diagnostics, analysis.nativeCheckAllowed());
    }
}
