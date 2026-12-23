package com.cloudarc.aws;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;

/**
 * Lets a request through only if it carries the shared access token from Secrets Manager. This keeps a demo
 * deployment closed to the public. It does not identify users; see docs/SECURITY.md.
 */
public final class AuthorizerHandler extends JsonHandler {
    private static final long CACHE_NANOS = Duration.ofMinutes(5).toNanos();
    private final Supplier<String> secret;
    private String cached;
    private long cachedAt;

    public AuthorizerHandler() {
        SecretsManagerClient client = AwsApp.secrets();
        String arn = AwsApp.env("ACCESS_TOKEN_SECRET_ARN");
        this.secret = () -> client.getSecretValue(GetSecretValueRequest.builder().secretId(arn).build()).secretString();
    }

    AuthorizerHandler(Supplier<String> secret) {
        this.secret = secret;
    }

    @Override
    Object handle(JsonNode e) {
        String given = e.at("/headers/authorization").asText("").replaceFirst("(?i)^Bearer ", "").trim();
        if (cached == null || System.nanoTime() - cachedAt > CACHE_NANOS) {
            cached = secret.get();
            cachedAt = System.nanoTime();
        }
        boolean ok = !given.isEmpty() && MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8),
                cached.getBytes(StandardCharsets.UTF_8));
        return Map.of("isAuthorized", ok);
    }
}
