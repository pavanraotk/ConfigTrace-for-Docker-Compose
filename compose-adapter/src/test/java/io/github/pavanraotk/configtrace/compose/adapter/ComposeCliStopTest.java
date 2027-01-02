package io.github.pavanraotk.configtrace.compose.adapter;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Stopping docker must never stop a program that docker did not start. Needs no Docker. */
class ComposeCliStopTest {

    /** What Java reports for a process that has ended can be unrelated programs, so it must not even be asked. */
    @Test
    void neverLooksForChildrenOfAProcessThatHasEnded() throws Exception {
        Process ended = java("-version");
        ended.getInputStream().readAllBytes();
        ended.waitFor();
        ComposeCli.stop(new ProcessView(ended) {
            @Override
            public Stream<ProcessHandle> descendants() {
                throw new AssertionError("asked for the children of a process that has ended");
            }
        });
    }

    @Test
    void stopsOnlyWhatARunningProcessStarted() throws Exception {
        Process running = waiting();
        Process child = waiting();
        try {
            ComposeCli.stop(new ProcessView(running) {
                @Override
                public Stream<ProcessHandle> descendants() {
                    return Stream.of(new Untouchable(ProcessHandle.current()), child.toHandle());
                }
            });
            assertTrue(running.waitFor(10, TimeUnit.SECONDS));
            assertTrue(child.waitFor(10, TimeUnit.SECONDS));
        } finally {
            running.destroyForcibly();
            child.destroyForcibly();
        }
    }

    /** Waits for input that never comes. */
    public static final class Waiting {
        public static void main(String[] args) throws Exception {
            System.in.read();
        }
    }

    private static Process waiting() throws Exception {
        return java("-cp", System.getProperty("java.class.path"), Waiting.class.getName());
    }

    private static Process java(String... arguments) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        builder.command().addAll(java.util.List.of(arguments));
        return builder.redirectErrorStream(true).start();
    }

    /** A real process whose children a test can replace. */
    private static class ProcessView extends Process {
        private final Process real;

        ProcessView(Process real) {
            this.real = real;
        }

        @Override public OutputStream getOutputStream() { return real.getOutputStream(); }
        @Override public InputStream getInputStream() { return real.getInputStream(); }
        @Override public InputStream getErrorStream() { return real.getErrorStream(); }
        @Override public int waitFor() throws InterruptedException { return real.waitFor(); }
        @Override public int exitValue() { return real.exitValue(); }
        @Override public void destroy() { real.destroy(); }
        @Override public Process destroyForcibly() { return real.destroyForcibly(); }
        @Override public boolean isAlive() { return real.isAlive(); }
        @Override public ProcessHandle.Info info() { return real.info(); }
    }

    /** Stands for a program that was running before docker started. */
    private record Untouchable(ProcessHandle real) implements ProcessHandle {
        @Override public long pid() { return real.pid(); }
        @Override public Optional<ProcessHandle> parent() { return real.parent(); }
        @Override public Stream<ProcessHandle> children() { return real.children(); }
        @Override public Stream<ProcessHandle> descendants() { return real.descendants(); }
        @Override public Info info() { return real.info(); }
        @Override public CompletableFuture<ProcessHandle> onExit() { return real.onExit(); }
        @Override public boolean supportsNormalTermination() { return false; }
        @Override public boolean destroy() { throw new AssertionError("stopped an unrelated program"); }
        @Override public boolean destroyForcibly() { throw new AssertionError("stopped an unrelated program"); }
        @Override public boolean isAlive() { return true; }
        @Override public int compareTo(ProcessHandle other) { return real.compareTo(other); }
    }
}
