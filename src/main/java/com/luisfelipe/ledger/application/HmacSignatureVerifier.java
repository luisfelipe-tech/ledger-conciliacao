package com.luisfelipe.ledger.application;

import com.luisfelipe.ledger.domain.InvalidWebhookSignatureException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class HmacSignatureVerifier {

    private static final String HMAC_SHA256 = "HmacSHA256";

    private final byte[] secretBytes;

    public HmacSignatureVerifier(@Value("${ledger.pix.webhook-secret}") String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("ledger.pix.webhook-secret must not be blank");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
    }

    public void verify(byte[] rawBody, String providedSignatureHex) {
        if (rawBody == null || providedSignatureHex == null || providedSignatureHex.isBlank()) {
            throw new InvalidWebhookSignatureException();
        }
        byte[] expected = computeHmac(rawBody);
        byte[] provided;
        try {
            provided = HexFormat.of().parseHex(providedSignatureHex.trim().toLowerCase());
        } catch (IllegalArgumentException ex) {
            throw new InvalidWebhookSignatureException();
        }
        if (!MessageDigest.isEqual(expected, provided)) {
            throw new InvalidWebhookSignatureException();
        }
    }

    public String signHex(byte[] rawBody) {
        return HexFormat.of().formatHex(computeHmac(rawBody));
    }

    private byte[] computeHmac(byte[] data) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secretBytes, HMAC_SHA256));
            return mac.doFinal(data);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", ex);
        }
    }
}
