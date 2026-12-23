package com.cloudarc.local;

import com.cloudarc.core.model.DocumentRecord;
import com.cloudarc.core.port.TransferUrls;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Expiring HMAC-signed URLs, so the browser follows the same upload steps as it does with S3 presigned URLs. */
final class SignedLocalUrls implements TransferUrls {
    static final Duration LIFETIME = Duration.ofMinutes(5);
    private final byte[] key = new byte[32];
    private final Clock clock;

    SignedLocalUrls(Clock clock) {
        this.clock = clock;
        new SecureRandom().nextBytes(key);
    }

    @Override
    public Ticket upload(DocumentRecord r) {
        return ticket("PUT", r.id(), Map.of("Content-Type", "application/pdf"));
    }

    @Override
    public Ticket download(DocumentRecord r) {
        return ticket("GET", r.id(), Map.of());
    }

    private Ticket ticket(String method, String id, Map<String, String> headers) {
        Instant expires = clock.instant().plus(LIFETIME);
        long e = expires.getEpochSecond();
        return new Ticket(method, "/api/local/files/" + id + "?expires=" + e + "&signature=" + sign(method, id, e),
                headers, expires);
    }

    boolean valid(String method, String id, String expires, String signature) {
        if (expires == null || signature == null || !expires.matches("\\d{1,12}")) {
            return false;
        }
        long e = Long.parseLong(expires);
        return clock.instant().getEpochSecond() <= e && MessageDigest.isEqual(
                sign(method, id, e).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String method, String id, long expires) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((method + "\n" + id + "\n" + expires)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
