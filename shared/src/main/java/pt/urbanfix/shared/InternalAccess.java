package pt.urbanfix.shared;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class InternalAccess {
    private final String secret;

    public InternalAccess(@Value("${urbanfix.internal.secret}") String secret) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("UrbanFix internal credentials must contain at least 32 UTF-8 bytes.");
        }
        this.secret = secret;
    }

    public String credential() {
        return secret;
    }

    public void require(String received) {
        if (received == null || !MessageDigest.isEqual(
                secret.getBytes(StandardCharsets.UTF_8), received.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Internal service credentials are required.");
        }
    }
}
