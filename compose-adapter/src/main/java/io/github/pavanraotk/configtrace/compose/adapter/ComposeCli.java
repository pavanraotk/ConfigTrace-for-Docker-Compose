package io.github.pavanraotk.configtrace.compose.adapter;

import io.github.pavanraotk.configtrace.compose.core.resolution.ComposeRules;
import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * Runs {@code docker compose config}, which renders configuration and never starts, builds or pulls anything.
 *
 * <p>Arguments are passed as a list, never through a shell. Besides {@code version}, only {@code config --format json} is used:
 * {@code config --environment} prints the entire process environment, including unrelated secrets.
 */
public final class ComposeCli {

    /** Also guards memory: the largest output that will be read from either stream. */
    private static final int MAX_OUTPUT_BYTES = 10_000_000;

    private final Path docker;
    private final Duration timeout;

    /** @param docker absolute path of the docker executable, chosen by the caller */
    public ComposeCli(Path docker, Duration timeout) {
        if (!docker.isAbsolute()) {
            throw new IllegalArgumentException("docker path must be absolute");
        }
        this.docker = docker;
        this.timeout = timeout;
    }

    static List<String> arguments(Path docker, ResolutionContext context) {
        List<String> command = new ArrayList<>(List.of(docker.toString(), "compose"));
        for (Path file : context.interpolationFiles()) {
            command.addAll(List.of("--env-file", file.toString()));
        }
        for (Path file : context.composeFiles()) {
            command.addAll(List.of("-f", file.toString()));
        }
        command.addAll(List.of("config", "--format", "json"));
        return command;
    }

    /**
     * Blocks until Compose finishes, so call it from a background thread.
     *
     * @param cancelled polled while waiting; the process is killed when it returns true
     */
    public NativeResult config(ResolutionContext context, BooleanSupplier cancelled) {
        Output output = run(arguments(docker, context), context, cancelled);
        if (output.failure() != null) {
            return NativeResult.failed(output.failure());
        }
        return output.exitValue() == 0
                ? NativeConfigParser.parse(output.stdout())
                : NativeResult.failed(NativeResult.Failure.classify(output.stderr()));
    }

    /** Returns the lookup rules of the installed version, or the current ones if it cannot be determined. */
    public ComposeRules rules(ResolutionContext context, BooleanSupplier cancelled) {
        Output output = run(List.of(docker.toString(), "compose", "version", "--short"), context, cancelled);
        return output.failure() == null && output.exitValue() == 0 ? ComposeRules.of(output.stdout()) : ComposeRules.CURRENT;
    }

    /** @param failure null if the process ran to its end, whatever its exit value */
    private record Output(NativeResult.Failure failure, int exitValue, String stdout, String stderr) {

        static Output failed(NativeResult.Failure failure) {
            return new Output(failure, -1, "", "");
        }

        /** Omits the streams, which can contain secrets. */
        @Override
        public String toString() {
            return "Output " + failure + " " + exitValue;
        }
    }

    private Output run(List<String> command, ResolutionContext context, BooleanSupplier cancelled) {
        ProcessBuilder builder = new ProcessBuilder(command).directory(context.projectDirectory().toFile());
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.putAll(context.processEnvironment());

        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            return Output.failed(NativeResult.Failure.UNAVAILABLE);
        }
        try {
            process.getOutputStream().close();
            CompletableFuture<String> stdout = read(process.getInputStream());
            CompletableFuture<String> stderr = read(process.getErrorStream());
            long deadline = System.nanoTime() + timeout.toNanos();
            while (!process.waitFor(50, TimeUnit.MILLISECONDS)) {
                if (cancelled.getAsBoolean()) {
                    return Output.failed(NativeResult.Failure.CANCELLED);
                }
                if (System.nanoTime() > deadline) {
                    return Output.failed(NativeResult.Failure.TIMED_OUT);
                }
            }
            Output output = new Output(null, process.exitValue(), stdout.join(), stderr.join());
            // Compose can finish before the first poll; a cancelled check must still not verify anything.
            return cancelled.getAsBoolean() ? Output.failed(NativeResult.Failure.CANCELLED) : output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Output.failed(NativeResult.Failure.CANCELLED);
        } catch (IOException | CompletionException e) {
            return Output.failed(NativeResult.Failure.UNREADABLE_OUTPUT);
        } finally {
            stop(process);
        }
    }

    /**
     * Stops docker, and compose, which docker runs as a child process, if docker is still running. Once a process has ended,
     * its number says nothing: Windows reuses numbers, and remembers a parent's number after the parent is gone. Java would
     * then report unrelated programs, whose dead parent once had this number, as descendants.
     */
    static void stop(Process process) {
        Instant started = process.info().startInstant().orElse(null);
        if (!process.isAlive()) {
            return;
        }
        if (started != null) {
            // Checked again here, because docker may end at any moment.
            process.descendants()
                    .filter(child -> child.info().startInstant().map(each -> !each.isBefore(started)).orElse(false))
                    .forEach(ProcessHandle::destroyForcibly);
        }
        process.destroyForcibly();
    }

    private static CompletableFuture<String> read(InputStream stream) {
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try (stream) {
                byte[] bytes = stream.readNBytes(MAX_OUTPUT_BYTES + 1);
                if (bytes.length > MAX_OUTPUT_BYTES) {
                    throw new IOException("Output too large");
                }
                result.complete(new String(bytes, StandardCharsets.UTF_8));
            } catch (IOException e) {
                result.completeExceptionally(e);
            }
        });
        return result;
    }
}
