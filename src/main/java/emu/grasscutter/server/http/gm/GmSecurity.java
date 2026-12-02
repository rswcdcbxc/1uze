package emu.grasscutter.server.http.gm;

import emu.grasscutter.Grasscutter;
import io.javalin.http.Context;
import java.util.Set;

/**
 * Resolves the caller of a panel route and enforces the permission each route needs.
 *
 * <p>Everything a handler does goes through here, so there is exactly one place where "who is this
 * and may they" is answered.
 */
public final class GmSecurity {
    public static final String TOKEN_HEADER = "X-GM-Token";

    private GmSecurity() {}

    /** The authenticated caller. {@code uid} is the game UID bound at registration. */
    public record Principal(
            String username,
            GmRole role,
            Integer uid,
            Set<GmPermission> permissions,
            boolean owner) {
        public boolean has(GmPermission permission) {
            return owner || permissions.contains(permission);
        }
    }

    /** The caller, or null with a 401 already written. */
    public static Principal authenticate(Context ctx) {
        var session = GmSessions.resolve(ctx.header(TOKEN_HEADER));
        if (session == null) {
            GmJson.error(ctx, 401, "未登录或登录已过期。");
            return null;
        }

        // The built-in login has no account row: it always holds every permission.
        if (session.owner()) {
            return new Principal(
                    GmSessions.OWNER_USERNAME,
                    GmRole.OWNER,
                    null,
                    java.util.EnumSet.allOf(GmPermission.class),
                    true);
        }

        var user = GmUserStore.find(session.username());
        if (user.isEmpty()) {
            GmSessions.revoke(ctx.header(TOKEN_HEADER));
            GmJson.error(ctx, 401, "账号不存在，请重新登录。");
            return null;
        }

        var account = user.get();
        if (!account.enabled) {
            GmSessions.revoke(ctx.header(TOKEN_HEADER));
            GmJson.error(ctx, 403, "账号已被停用。");
            return null;
        }

        return new Principal(
                account.username,
                account.role(),
                account.uid,
                account.effectivePermissions(),
                false);
    }

    /** The caller, or null with a 401/403 already written. */
    public static Principal require(Context ctx, GmPermission permission) {
        var principal = authenticate(ctx);
        if (principal == null) return null;
        if (!principal.has(permission)) {
            GmJson.error(ctx, 403, "没有该功能的权限。");
            return null;
        }
        return principal;
    }

    /** Logs a rejected action, so an attempt leaves a trace. */
    public static void deny(Context ctx, Principal principal, String what) {
        Grasscutter.getLogger()
                .warn(
                        "面板: {} ({}) 尝试执行无权限操作: {}",
                        principal == null ? "?" : principal.username(),
                        ctx.ip(),
                        what);
    }
}
