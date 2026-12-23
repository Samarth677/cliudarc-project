package com.cloudarc.core.service;

import com.cloudarc.core.error.ProcessingException;
import com.cloudarc.core.error.ValidationException;
import java.nio.charset.StandardCharsets;

/** Checks applied before a URL is issued, and again against the real bytes once they arrive. */
public record UploadRules(long maxBytes, int maxPages) {
    public static final UploadRules DEFAULT = new UploadRules(20L * 1024 * 1024, 100);
    /** The PDF header may be preceded by a little junk, so the start of the file is searched, as readers do. */
    public static final int HEADER_WINDOW = 1024;
    private static final int MAX_FILENAME = 200;

    public String requireFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            throw new ValidationException("filename", "is required");
        }
        // Drop any path the client sent, then anything that is unsafe in a header, a log line or a page.
        String name = filename.substring(Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')) + 1)
                .replaceAll("[\\p{Cntrl}<>:\"|?*]", "_").trim();
        if (!name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf") || name.length() <= 4) {
            throw new ValidationException("filename", "must end in .pdf");
        }
        if (name.length() > MAX_FILENAME) {
            name = name.substring(0, MAX_FILENAME - 4) + ".pdf";
        }
        return name;
    }

    public void requireContentType(String contentType) {
        if (!"application/pdf".equalsIgnoreCase(contentType)) {
            throw new ValidationException("contentType", "must be application/pdf");
        }
    }

    public void requireSize(long size) {
        if (size <= 0) {
            throw new ValidationException("sizeBytes", "must be greater than zero");
        }
        if (size > maxBytes) {
            throw new ValidationException("sizeBytes", "must be at most " + maxBytes / (1024 * 1024) + " MB");
        }
    }

    /** The declared name and type prove nothing, so the stored object is checked too. */
    public void requirePdfContent(long size, byte[] leadingBytes) {
        if (size <= 0) {
            throw new ProcessingException("EMPTY_FILE", "The uploaded file is empty.");
        }
        if (size > maxBytes) {
            throw new ProcessingException("FILE_TOO_LARGE",
                    "The file is larger than the " + maxBytes / (1024 * 1024) + " MB limit.");
        }
        if (!new String(leadingBytes, StandardCharsets.ISO_8859_1).contains("%PDF-")) {
            throw new ProcessingException("NOT_A_PDF", "The file does not contain PDF data.");
        }
    }
}
