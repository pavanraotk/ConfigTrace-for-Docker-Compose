package io.github.pavanraotk.configtrace.compose.adapter;

import io.github.pavanraotk.configtrace.compose.core.resolution.ResolutionContext;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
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
 * <p>Arguments are passed as a list, never through a shell. Only {@code config --format json} is used:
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
        ProcessBuilder builder = new ProcessBuilder(arguments(docker, context))
                .directory(context.projectDirectory().toFile());
        Map<String, String> environment = builder.environment();
        environment.clear();
        environment.putAll(context.processEnvironment());

        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            return NativeResult.failed(NativeResult.Failure.UNAVAILABLE);
        }
        try {
            process.getOutputStream().close();
            CompletableFuture<String> output = read(process.getInputStream());
            CompletableFuture<String> errors = read(process.getErrorStream());
            long deadline = System.nanoTime() + timeout.toNanos();
            while (!process.waitFor(50, TimeUnit.MILLISECONDS)) {
                if (cancelled.getAsBoolean()) {
                    return NativeResult.failed(NativeResult.Failure.CANCELLED);
                }
                if (System.nanoTime() > deadline) {
                    return NativeResult.failed(NativeResult.Failure.TIMED_OUT);
                }
            }
            String json = output.join();
            String stderr = errors.join();
            if (cancelled.getAsBoolean()) {
                // Compose can finish before the first poll; a cancelled check must still not verify anything.
                return NativeResult.failed(NativeResult.Failure.CANCELLED);
            }
            return process.exitValue() == 0
                    ? NativeConfigParser.parse(json)
                    : NativeResult.failed(NativeResult.Failure.classify(stderr));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NativeResult.failed(NativeResult.Failure.CANCELLED);
        } catch (IOException | CompletionException e) {
            return NativeResult.failed(NativeResult.Failure.UNREADABLE_OUTPUT);
        } finally {
            // docker runs compose as a child process, so stop that as well.
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }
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
