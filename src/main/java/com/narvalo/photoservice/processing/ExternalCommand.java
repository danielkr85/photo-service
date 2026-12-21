package com.narvalo.photoservice.processing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs a command-line tool (vips, ffmpeg, ffprobe) with a timeout. Output goes to a temporary file rather than a pipe,
 * so a chatty tool can never block on a full pipe buffer.
 */
public final class ExternalCommand {

    private ExternalCommand() {}

    public record Result(int exitCode, String output) {

        public boolean ok() {
            return exitCode == 0;
        }

        /** The last part of the output, on one line: enough to explain a failure. */
        public String summary() {
            String oneLine = output.strip().replaceAll("\\s+", " ");
            return oneLine.length() > 400 ? "…" + oneLine.substring(oneLine.length() - 400) : oneLine;
        }
    }

    /** True if {@code command} (e.g. {@code [ffmpeg, -version]}) runs and exits 0. */
    public static boolean available(List<String> command) {
        try {
            return run(command, Duration.ofSeconds(15)).ok();
        } catch (Exception e) {
            return false;
        }
    }

    public static Result run(List<String> command, Duration timeout) throws IOException, InterruptedException {
        Path log = Files.createTempFile("cmd-", ".log");
        try {
            Process process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile())
                    .redirectInput(ProcessBuilder.Redirect.from(nullFile()))
                    .start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                throw new IOException(command.getFirst() + " did not finish within " + timeout.toMinutes() + " min");
            }
            return new Result(process.exitValue(), Files.readString(log, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(log);
        }
    }

    private static java.io.File nullFile() {
        return new java.io.File(System.getProperty("os.name").startsWith("Windows") ? "NUL" : "/dev/null");
    }
}
