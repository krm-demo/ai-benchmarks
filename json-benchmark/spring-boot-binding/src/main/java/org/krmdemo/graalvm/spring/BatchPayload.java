package org.krmdemo.graalvm.spring;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Stands in for a JSONB payload that a DAO reads and writes by calling ObjectMapper itself.
 * Only this root type is named in {@code @RegisterReflectionForBinding};
 * {@link BatchStep}, {@link StepDetails} and {@link BatchStatus} are reached through its components.
 */
public record BatchPayload(
    UUID batchId,
    BatchStatus batchStatus,
    List<BatchStep> steps,
    Map<String, String> attributes,
    Instant createdAt) {

    public enum BatchStatus { DRAFT, ACTIVE, DONE }

    public record BatchStep(String name, int order, StepDetails details) {
    }

    public record StepDetails(String note, List<String> labels) {
    }
}
