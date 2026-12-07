package org.krmdemo.graalvm.spring;

import java.time.Instant;

/** Registered programmatically by {@link JacksonHints.ActivityEventHints}. */
public record ActivityEvent(String actor, String action, Instant at) {
}
