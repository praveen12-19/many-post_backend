package com.manypost.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.manypost.common.config.AppProperties;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class TokenCryptoServiceTest {

    @Test
    void encryptAndDecrypt_roundTripSucceeds() {
        byte[] keyBytes = new byte[32];
        for (int i = 0; i < 32; i++) {
            keyBytes[i] = (byte) (i + 1);
        }
        String encodedKey = Base64.getEncoder().encodeToString(keyBytes);

        AppProperties props = new AppProperties(
                "Asia/Kolkata",
                null,
                null,
                new AppProperties.Security(encodedKey),
                null,
                null,
                null,
                null
        );

        TokenCryptoService service = new TokenCryptoService(props);

        String plaintext = "my-secret-oauth-refresh-token-12345";
        String encrypted = service.encrypt(plaintext);

        assertNotEquals(plaintext, encrypted);
        assertEquals(plaintext, service.decrypt(encrypted));
        assertNull(service.encrypt(null));
        assertNull(service.decrypt(null));
    }
}
