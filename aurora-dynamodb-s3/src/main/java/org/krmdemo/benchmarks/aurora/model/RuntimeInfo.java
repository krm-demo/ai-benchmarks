package org.krmdemo.benchmarks.aurora.model;

import java.time.Instant;

/**
 * The process that handled a save.
 *
 * @param fullHostName host name of the machine
 * @param startedAt    when the process started
 * @param buildNumber  build of the code, for example {@code 42-1a2b3c4}
 */
public record RuntimeInfo(
        String fullHostName,
        Instant startedAt,
        String buildNumber) {
}
