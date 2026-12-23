package com.cloudarc.core.port;

/** Starts processing in the background. Launching the same document and attempt twice must have no extra effect. */
public interface WorkflowLauncher {
    void launch(String documentId, int attempt);
}
