package com.narvalo.photoservice.processing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs a command-line tool (vips, ffmpeg, ffprobe) with a timeout. Standard output and standard error go to separate
 * temporary files rather than pipes, so a chatty tool can never block on a full pipe buffer, and a warning on
 * standard error never ends up inside output that must be parsed (ffprobe's JSON, vipsheader's numbers).
 */
public final class ExternalCommand {

    /** How much of a tool's messages a failure keeps for the admin's job details. */
    private static final int DETAIL_CHARS = 4000;

    private ExternalCommand() {}

    /**
     * @param output standard output
     * @param errors standard error: warnings and error messages
     */
    public record Result(List<String> command, int exitCode, String output, String errors) {

        public boolean ok() {
            return exitCode == 0;
        }

        /** The last part of the tool's messages, on one line: enough to explain a failure. */
        public String summary() {
            String text = errors.isBlank() ? output : errors;
            String oneLine = text.strip().replaceAll("\\s+", " ");
            return oneLine.length() > 400 ? "…" + oneLine.substring(oneLine.length() - 400) : oneLine;
        }

        /** The tool, its exit code and the end of its messages, for an admin looking into a failure. */
        public String detail() {
            String messages = (errors.isBlank() ? output : errors).strip();
            if (messages.length() > DETAIL_CHARS) {
                messages = "…" + messages.substring(messages.length() - DETAIL_CHARS);
            }
            return "$ " + String.join(" ", command) + "\nexit code " + exitCode
                    + (messages.isEmpty() ? "" : "\n" + messages);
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
        Path out = Files.createTempFile("cmd-", ".out");
        Path err = Files.createTempFile("cmd-", ".err");
        try {
            Process process = new ProcessBuilder(command)
                    .redirectOutput(out.toFile())
                    .redirectError(err.toFile())
                    .redirectInput(ProcessBuilder.Redirect.from(nullFile()))
                    .start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                throw new ToolFailedException(command.getFirst() + " did not finish within " + timeout.toMinutes()
                        + " min", "$ " + String.join(" ", command) + "\nstopped after " + timeout.toMinutes()
                        + " min\n" + tail(Files.readString(err, StandardCharsets.UTF_8)));
            }
            return new Result(List.copyOf(command), process.exitValue(), Files.readString(out, StandardCharsets.UTF_8),
                    Files.readString(err, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(out);
            Files.deleteIfExists(err);
        }
    }

    private static String tail(String text) {
        String stripped = text.strip();
        return stripped.length() > DETAIL_CHARS ? "…" + stripped.substring(stripped.length() - DETAIL_CHARS) : stripped;
    }

    private static java.io.File nullFile() {
        return new java.io.File(System.getProperty("os.name").startsWith("Windows") ? "NUL" : "/dev/null");
    }
}
