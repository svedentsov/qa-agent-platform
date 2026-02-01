package com.example.ragollama.agent.events.security;

import com.example.ragollama.shared.config.properties.GitHubProperties;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.Formatter;

@Service
@RequiredArgsConstructor
public class WebhookSecurityService {

    private final GitHubProperties gitHubProperties;

    private static final String HMAC_SHA256 = "HmacSHA256";

    public boolean isValidGitHubSignature(String payload, String signature) {
        if (!StringUtils.hasText(signature) || !signature.startsWith("sha256=")) {
            return false;
        }
        String expectedSignature = "sha256=" + calculateHmac(payload);
        return signature.equals(expectedSignature);
    }

    private String calculateHmac(@NotNull String data) {
        try {
            SecretKeySpec secretKeySpec = new SecretKeySpec(gitHubProperties.webhookSecret().getBytes(StandardCharsets.UTF_8), HMAC_SHA256);
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(secretKeySpec);
            byte[] hmac = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return toHexString(hmac);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new RuntimeException("Не удалось вычислить HMAC-подпись", e);
        }
    }

    private String toHexString(byte[] bytes) {
        try (Formatter formatter = new Formatter()) {
            for (byte b : bytes) {
                formatter.format("%02x", b);
            }
            return formatter.toString();
        }
    }
}
