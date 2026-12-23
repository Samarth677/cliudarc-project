package com.cloudarc.local;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Settings read from environment variables. See .env.example. */
record LocalConfig(int port, Path dataDir, Path webDir, Path samplesDir, List<String> allowedOrigins) {
    static LocalConfig from(Map<String, String> env) {
        return new LocalConfig(Integer.parseInt(env.getOrDefault("CLOUDARC_PORT", "8080")),
                Path.of(env.getOrDefault("CLOUDARC_DATA_DIR", "data")),
                Path.of(env.getOrDefault("CLOUDARC_WEB_DIR", "frontend/dist")),
                Path.of(env.getOrDefault("CLOUDARC_SAMPLES_DIR", "samples")),
                List.of(env.getOrDefault("CLOUDARC_ALLOWED_ORIGINS", "http://localhost:5173").split("\\s*,\\s*")));
    }
}
