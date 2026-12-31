package io.github.pavanraotk.configtrace.compose.adapter;

import io.github.pavanraotk.configtrace.compose.core.model.Analysis;
import io.github.pavanraotk.configtrace.compose.core.resolution.EnvironmentResolver;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import io.github.pavanraotk.configtrace.compose.core.resolution.SourceReader;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Analyses a project and verifies it, making sure both steps saw the same file contents. */
public final class AnalysisRunner {

    /** @param files every file that was looked for, whether or not it exists */
    public record Outcome(Analysis analysis, Set<Path> files) {}

    private AnalysisRunner() {}

    /**
     * @param cli          native Compose, or null to skip verification
     * @param skippedBecause explanation shown when {@code cli} is null
     */
    public static Outcome run(
            ResolutionContext invocation, SourceReader reader, ComposeCli cli, String skippedBecause, BooleanSupplier cancelled) {
        ResolutionContext context = cli == null ? invocation : invocation.withRules(cli.rules(invocation, cancelled));
        Map<Path, Optional<String>> seen = new LinkedHashMap<>();
        Analysis analysis = EnvironmentResolver.resolve(context, path -> seen.computeIfAbsent(path, reader::read));
        Set<Path> files = Set.copyOf(seen.keySet());
        if (cli == null) {
            return new Outcome(NativeVerifier.notVerified(analysis, skippedBecause), files);
        }
        Analysis verified = NativeVerifier.verify(analysis, context, cli, cancelled);
        boolean changed = seen.entrySet().stream().anyMatch(e -> !reader.read(e.getKey()).equals(e.getValue()));
        return new Outcome(
                changed ? NativeVerifier.notVerified(analysis, "files changed during the analysis; refresh to try again") : verified,
                files);
    }
}
