package com.cloudarc.core.model;

import java.time.Instant;

public record TimelineEvent(DocumentStatus status, Instant at, int attempt, String note) {
}
