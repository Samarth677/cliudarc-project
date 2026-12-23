package com.cloudarc.core.api;

import java.util.List;

/** What the Settings page shows. Must never contain credentials, account IDs or resource ARNs. */
public record RuntimeInfo(String mode, String version, String engine, boolean ocrAvailable, long maxUploadBytes,
                          int maxPages, int uploadUrlSeconds, List<Integration> integrations) {
    public record Integration(String name, boolean active, String detail) {
    }
}
