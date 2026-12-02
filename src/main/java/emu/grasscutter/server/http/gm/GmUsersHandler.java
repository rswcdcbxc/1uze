package emu.grasscutter.server.http.gm;

import com.google.gson.JsonParser;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Account management: who exists, what tier they are on, and what they may do.
 *
 * <p>Only the owner has {@link GmPermission#USERS} by default, which is what "the main admin opens
 * permissions for players" amounts to: promote to ADMIN, or grant a single capability.
 */
public final class GmUsersHandler {
    public void register(RoutesConfig routes) {
        routes.get("/gm/api/users", this::list);
        routes.patch("/gm/api/users/{username}", this::update);
    }

    private void list(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.USERS);
        if (me == null) return;

        var users = new ArrayList<Map<String, Object>>();
        for (var user : GmUserStore.all()) {
            users.add(view(user));
        }

        GmJson.write(ctx, 200, Map.of("users", users, "roles", roleNames()));
    }

    private void update(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.USERS);
        if (me == null) return;

        var username = ctx.pathParam("username");
        var found = GmUserStore.find(username);
        if (found.isEmpty()) {
            GmJson.error(ctx, 400, "没有这个账号。");
            return;
        }

        var user = found.get();
        var changed = false;

        var role = GmJson.field(ctx, "role");
        if (role != null) {
            var parsed = GmRole.parse(role);
            if (parsed == GmRole.OWNER) {
                GmJson.error(ctx, 400, "OWNER 是控制台内置账号，不能授予。");
                return;
            }
            user.role = parsed.name();
            changed = true;
        }

        var permissions = jsonStrings(ctx, "permissions");
        if (permissions != null) {
            var kept = new ArrayList<String>();
            for (var key : permissions) {
                var permission = GmPermission.byKey(key);
                if (permission != null) kept.add(permission.key());
            }
            user.permissions = kept;
            changed = true;
        }

        var enabled = GmJson.boolField(ctx, "enabled");
        if (enabled != null) {
            user.enabled = enabled;
            changed = true;
        }

        if (!changed) {
            GmJson.error(ctx, 400, "没有需要修改的字段。");
            return;
        }

        GmUserStore.save(user);
        if (!user.enabled) GmSessions.revokeUser(user.username);

        GmJson.write(ctx, 200, Map.of("user", view(user)));
    }

    /** A body array of strings, or null when the field is absent. */
    private static List<String> jsonStrings(Context ctx, String name) {
        try {
            var element = JsonParser.parseString(ctx.body()).getAsJsonObject().get(name);
            if (element == null || !element.isJsonArray()) return null;

            var result = new ArrayList<String>();
            for (var item : element.getAsJsonArray()) {
                if (item.isJsonPrimitive()) result.add(item.getAsString());
            }
            return result;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Map<String, Object> view(GmUser user) {
        var view = new LinkedHashMap<String, Object>();
        view.put("username", user.username);
        view.put("role", user.role().name());
        view.put("permissions", user.permissionKeys());
        view.put("extraPermissions", user.permissions);
        view.put("uid", user.uid == null ? 0 : user.uid);
        view.put("enabled", user.enabled);
        view.put("createdAt", user.createdAt);
        view.put("createdBy", user.createdBy == null ? "" : user.createdBy);
        view.put("lastLoginAt", user.lastLoginAt);
        return view;
    }

    private static List<String> roleNames() {
        var roles = new ArrayList<String>();
        for (var role : GmRole.values()) {
            if (role != GmRole.OWNER) roles.add(role.name());
        }
        return roles;
    }
}
