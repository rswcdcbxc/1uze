package emu.grasscutter.server.http.gm;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Five wrong passwords from one address lock that address out for ten minutes. */
final class LoginLimiter {
    private static final int MAX_FAILURES = 5;
    private static final long LOCKOUT_MILLIS = 10 * 60 * 1000L;

    private record Failures(int count, long since) {}

    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    boolean locked(String address) {
        var key = key(address);
        var entry = failures.get(key);
        if (entry == null) return false;
        if (System.currentTimeMillis() - entry.since() > LOCKOUT_MILLIS) {
            failures.remove(key);
            return false;
        }
        return entry.count() >= MAX_FAILURES;
    }

    void fail(String address) {
        failures.merge(
                key(address),
                new Failures(1, System.currentTimeMillis()),
                (old, one) -> new Failures(old.count() + 1, old.since()));
    }

    void reset(String address) {
        failures.remove(key(address));
    }

    private static String key(String address) {
        return address == null ? "?" : address;
    }
}
