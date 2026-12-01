package com.manypost.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
public class DefaultMediaCommandRunner implements MediaCommandRunner {

    @Override
    public CommandResult run(List<String> command, Duration timeout) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            process = pb.start();

            Process started = process;
            CompletableFuture<String> stdoutFuture = CompletableFuture.supplyAsync(() -> readAll(started.getInputStream()));
            CompletableFuture<String> stderrFuture = CompletableFuture.supplyAsync(() -> readAll(started.getErrorStream()));

            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("Media command timed out after " + timeout.toSeconds() + "s: " + command.getFirst());
            }

            String stdout = stdoutFuture.join();
            String stderr = stderrFuture.join();
            return new CommandResult(process.exitValue(), stdout, stderr);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            if (process != null) {
                process.destroyForcibly();
            }
            throw new IllegalStateException("Interrupted while running media command: " + command.getFirst(), ex);
        } catch (IOException ex) {
            throw new IllegalStateException(
                    "Failed to start '" + command.getFirst() + "'. Ensure ffmpeg and ffprobe are installed.",
                    ex
            );
        }
    }

    private String readAll(InputStream in) {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            in.transferTo(out);
            return out.toString(StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return "";
        }
    }
}
