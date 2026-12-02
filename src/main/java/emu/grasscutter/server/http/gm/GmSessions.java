package emu.grasscutter.server.http.gm;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Login sessions for the GM panel.
 *
 * <p>Only the token and the account name are kept here; the role and permissions are read from the
 * account row on every request, so a demotion or a disable takes effect immediately instead of at
 * the next login. Restarting the server drops every session, which is also when the console
 * password rotates.
 */
public final class GmSessions {
    /** {@code owner} marks the built-in console account, which has no database row. */
    public record Session(String username, boolean owner, long expiresAt) {}

    public static final String OWNER_USERNAME = "admin";

    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();

    private GmSessions() {}

    public static String issueOwner(int sessionHours) {
        return issue(new Session(OWNER_USERNAME, true, expiry(sessionHours)));
    }

    public static String issueUser(String username, int sessionHours) {
        return issue(new Session(username, false, expiry(sessionHours)));
    }

    public static Session resolve(String token) {
        if (token == null) return null;
        var session = SESSIONS.get(token);
        if (session == null) return null;
        if (System.currentTimeMillis() > session.expiresAt()) {
            SESSIONS.remove(token);
            return null;
        }
        return session;
    }

    public static void revoke(String token) {
        if (token != null) SESSIONS.remove(token);
    }

    /** Drops every session of an account, used when it is disabled or deleted. */
    public static void revokeUser(String username) {
        var key = GmUserStore.key(username);
        SESSIONS.entrySet().removeIf(entry -> GmUserStore.key(entry.getValue().username()).equals(key));
    }

    private static String issue(Session session) {
        var token = emu.grasscutter.server.http.HttpAuth.randomToken(32);
        SESSIONS.put(token, session);
        return token;
    }

    private static long expiry(int sessionHours) {
        var hours = sessionHours <= 0 ? 1 : sessionHours;
        return System.currentTimeMillis() + hours * 3_600_000L;
    }
}
