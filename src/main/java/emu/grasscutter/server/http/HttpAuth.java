package emu.grasscutter.server.http;

import emu.grasscutter.config.ConfigContainer.WebAuth;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Password check, session tokens, and a lockout for repeated wrong passwords from one address.
 *
 * <p>Shared by every password-protected browser surface, so a fix here reaches all of them. The
 * password is compared in constant time and is never stored: only the issued token is kept, with
 * its expiry.
 */
public final class HttpAuth {
    private static final int MAX_FAILURES = 5;
    private static final long LOCKOUT_MILLIS = 10 * 60 * 1000L;
    private static final SecureRandom RANDOM = new SecureRandom();

    private record Failures(int count, long since) {}

    private final boolean enabled;
    private final String password;
    private final int sessionHours;

    private final Map<String, Long> sessions = new ConcurrentHashMap<>();
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    public HttpAuth(boolean enabled, String password, int sessionHours) {
        this.enabled = enabled;
        this.password = password == null || password.isBlank() ? null : password;
        this.sessionHours = sessionHours;
    }

    /** Auth for a surface whose credentials come from config.json. */
    public static HttpAuth of(WebAuth options) {
        return new HttpAuth(options.enabled, options.effectivePassword(), options.sessionHours);
    }

    public static String randomToken(int bytes) {
        var buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
    }

    public boolean isLockedOut(String address) {
        var entry = failures.get(address);
        if (entry == null) return false;
        if (System.currentTimeMillis() - entry.since() > LOCKOUT_MILLIS) {
            failures.remove(address);
            return false;
        }
        return entry.count() >= MAX_FAILURES;
    }

    /** Returns a new session token, or null when the password is wrong. */
    public String login(String address, String password) {
        var configuredPassword = this.password;
        if (!this.enabled || configuredPassword == null) return null;

        var expected = configuredPassword.getBytes(StandardCharsets.UTF_8);
        var given = (password == null ? "" : password).getBytes(StandardCharsets.UTF_8);
        if (expected.length == 0 || !MessageDigest.isEqual(expected, given)) {
            failures.merge(
                    address,
                    new Failures(1, System.currentTimeMillis()),
                    (old, one) -> new Failures(old.count() + 1, old.since()));
            return null;
        }

        failures.remove(address);
        var token = randomToken(32);
        sessions.put(token, System.currentTimeMillis() + this.sessionHours * 3_600_000L);
        return token;
    }

    public boolean isValid(String token) {
        if (!this.enabled || this.password == null || token == null) return false;
        var expiry = sessions.get(token);
        if (expiry == null) return false;
        if (System.currentTimeMillis() > expiry) {
            sessions.remove(token);
            return false;
        }
        return true;
    }

    public void logout(String token) {
        if (token != null) sessions.remove(token);
    }
}
