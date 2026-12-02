package emu.grasscutter.server.http.gm;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Password hashing for web accounts: PBKDF2-HMAC-SHA256, per-password salt, constant-time compare.
 *
 * <p>The encoded form carries the parameters, so the iteration count can be raised later without
 * invalidating existing passwords: {@code pbkdf2$<iterations>$<salt>$<hash>}.
 */
public final class PasswordHash {
    private static final String PREFIX = "pbkdf2";
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 150_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHash() {}

    public static String hash(String password) {
        var salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        var derived = derive(password, salt, ITERATIONS);

        var encoder = Base64.getEncoder();
        return PREFIX
                + "$"
                + ITERATIONS
                + "$"
                + encoder.encodeToString(salt)
                + "$"
                + encoder.encodeToString(derived);
    }

    /** False for a malformed or unknown hash; never throws. */
    public static boolean verify(String password, String encoded) {
        if (password == null || encoded == null) return false;

        var parts = encoded.split("\\$");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) return false;

        try {
            var iterations = Integer.parseInt(parts[1]);
            var decoder = Base64.getDecoder();
            var salt = decoder.decode(parts[2]);
            var expected = decoder.decode(parts[3]);

            var actual = derive(password, salt, iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (Exception ignored) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt, int iterations) {
        var spec =
                new PBEKeySpec(
                        password.toCharArray(), salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (Exception exception) {
            throw new IllegalStateException("PBKDF2 is unavailable", exception);
        } finally {
            spec.clearPassword();
        }
    }

    /** UTF-8 bytes of a string, used by callers that need a stable comparison key. */
    static byte[] utf8(String value) {
        return value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8);
    }
}
