package com.manypost.media;

import java.time.Duration;
import java.util.List;

@FunctionalInterface
public interface MediaCommandRunner {

    CommandResult run(List<String> command, Duration timeout);

    record CommandResult(int exitCode, String stdout, String stderr) {}
}
