package emu.grasscutter.server.http.gm;

import emu.grasscutter.Grasscutter;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Login, logout, the session probe, and the two-step registration.
 *
 * <p>Two kinds of credential exist: the built-in {@code admin} account, whose password is generated
 * at every start and printed to the console, and ordinary accounts stored in {@code gm_users} with
 * a PBKDF2 hash. Both end up as a token in {@link GmSessions}.
 */
public final class GmAuthHandler {
    private final String ownerPassword;
    private final int sessionHours;
    private final LoginLimiter limiter = new LoginLimiter();

    public GmAuthHandler(String ownerPassword, int sessionHours) {
        this.ownerPassword = ownerPassword;
        this.sessionHours = sessionHours;
    }

    public void register(RoutesConfig routes) {
        routes.post("/gm/api/login", this::login);
        routes.post("/gm/api/logout", this::logout);
        routes.get("/gm/api/me", this::me);
        routes.post("/gm/api/register/start", this::registerStart);
        routes.post("/gm/api/register/confirm", this::registerConfirm);
    }

    // ---------------------------------------------------------------- login

    private void login(Context ctx) {
        var address = ctx.ip();
        if (limiter.locked(address)) {
            GmJson.error(ctx, 429, "密码错误次数过多，请 10 分钟后再试。");
            return;
        }

        var username = GmJson.field(ctx, "username");
        var password = GmJson.field(ctx, "password");
        if (username == null || username.isBlank() || password == null) {
            GmJson.error(ctx, 400, "请输入用户名和密码。");
            return;
        }
        username = username.trim();

        if (username.equalsIgnoreCase(GmSessions.OWNER_USERNAME)) {
            if (!sameSecret(ownerPassword, password)) {
                limiter.fail(address);
                Grasscutter.getLogger().warn("GM 面板: admin 密码错误，来自 {}", address);
                GmJson.error(ctx, 401, "密码错误。");
                return;
            }

            limiter.reset(address);
            var token = GmSessions.issueOwner(sessionHours);
            Grasscutter.getLogger().info("GM 面板: admin 登录，来自 {}", address);
            GmJson.write(
                    ctx,
                    200,
                    Map.of(
                            "token",
                            token,
                            "user",
                            principalView(
                                    GmSessions.OWNER_USERNAME,
                                    GmRole.OWNER,
                                    null,
                                    GmRole.OWNER.defaults())));
            return;
        }

        var found = GmUserStore.find(username);
        if (found.isEmpty() || !PasswordHash.verify(password, found.get().passwordHash)) {
            limiter.fail(address);
            GmJson.error(ctx, 401, "用户名或密码错误。");
            return;
        }

        var user = found.get();
        if (!user.enabled) {
            GmJson.error(ctx, 403, "账号已被管理员禁用。");
            return;
        }

        limiter.reset(address);
        user.lastLoginAt = System.currentTimeMillis();
        GmUserStore.save(user);

        var token = GmSessions.issueUser(user.username, sessionHours);
        Grasscutter.getLogger().info("GM 面板: {} 登录，来自 {}", user.username, address);
        GmJson.write(ctx, 200, Map.of("token", token, "user", userView(user)));
    }

    private void logout(Context ctx) {
        GmSessions.revoke(ctx.header(GmSecurity.TOKEN_HEADER));
        GmJson.write(ctx, 200, Map.of());
    }

    private void me(Context ctx) {
        var principal = GmSecurity.authenticate(ctx);
        if (principal == null) return;

        GmJson.write(
                ctx,
                200,
                Map.of(
                        "username", principal.username(),
                        "role", principal.role().name(),
                        "uid", principal.uid() == null ? 0 : principal.uid(),
                        "permissions", principal.permissions().stream().map(GmPermission::key).sorted().toList(),
                        "owner", principal.owner()));
    }

    // ----------------------------------------------------------- registration

    private void registerStart(Context ctx) {
        var username = GmJson.field(ctx, "username");
        var password = GmJson.field(ctx, "password");
        var uid = GmJson.intField(ctx, "uid");

        if (uid == null) {
            GmJson.error(ctx, 400, "请填写游戏内 UID。");
            return;
        }

        try {
            var started = GmRegistration.start(username, password, uid, ctx.ip());
            GmJson.write(
                    ctx,
                    200,
                    Map.of(
                            "challengeId", started.challengeId(),
                            "uid", started.uid(),
                            "expiresInSeconds", started.expiresInSeconds()));
        } catch (GmException exception) {
            GmJson.error(ctx, exception.status(), exception.getMessage());
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板: 注册申请失败", exception);
            GmJson.error(ctx, 500, "注册申请失败，请稍后再试。");
        }
    }

    private void registerConfirm(Context ctx) {
        var challengeId = GmJson.field(ctx, "challengeId");
        var code = GmJson.field(ctx, "code");

        try {
            var user = GmRegistration.confirm(challengeId, code);
            var token = GmSessions.issueUser(user.username, sessionHours);
            GmJson.write(ctx, 200, Map.of("token", token, "user", userView(user)));
        } catch (GmException exception) {
            GmJson.error(ctx, exception.status(), exception.getMessage());
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板: 注册确认失败", exception);
            GmJson.error(ctx, 500, "注册失败，请稍后再试。");
        }
    }

    // ------------------------------------------------------------------ views

    static Map<String, Object> userView(GmUser user) {
        var view = new LinkedHashMap<String, Object>();
        view.put("username", user.username);
        view.put("role", user.role().name());
        view.put("uid", user.uid == null ? 0 : user.uid);
        view.put("permissions", user.permissionKeys());
        view.put("owner", false);
        return view;
    }

    private static Map<String, Object> principalView(
            String username, GmRole role, Integer uid, java.util.Set<GmPermission> permissions) {
        var view = new LinkedHashMap<String, Object>();
        view.put("username", username);
        view.put("role", role.name());
        view.put("uid", uid == null ? 0 : uid);
        view.put(
                "permissions",
                permissions.stream().map(GmPermission::key).sorted().toList());
        view.put("owner", true);
        return view;
    }

    static List<String> permissionKeys(java.util.Set<GmPermission> permissions) {
        return permissions.stream().map(GmPermission::key).sorted().toList();
    }

    private static boolean sameSecret(String expected, String given) {
        return MessageDigest.isEqual(
                (expected == null ? "" : expected).getBytes(StandardCharsets.UTF_8),
                (given == null ? "" : given).getBytes(StandardCharsets.UTF_8));
    }
}
