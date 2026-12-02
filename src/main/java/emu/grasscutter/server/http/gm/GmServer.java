package emu.grasscutter.server.http.gm;

import static emu.grasscutter.config.Configuration.HTTP_INFO;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.config.ConfigContainer.Gm;
import io.javalin.Javalin;
import io.javalin.json.JavalinGson;

/**
 * The web panel's own HTTP listener, on {@code server.http.gm.bindPort}.
 *
 * <p>Keeping it off the dispatch port means the game-facing surface stays byte-for-byte what the
 * client expects, and the panel can be firewalled on its own port.
 *
 * <p>There is no built-in operator account and no password is generated at startup: every account
 * registers with a game UID it proves ownership of by mail. The first account to finish
 * registration gets every permission unless {@code server.http.gm.ownerUid} names another UID.
 */
public final class GmServer {
    private static volatile Javalin javalin;

    private GmServer() {}

    /** Starts the listener when enabled; a no-op otherwise. */
    public static void start() {
        var options = HTTP_INFO.gm;
        if (!options.enabled) return;
        if (javalin != null) return;

        var app = Javalin.create(config -> config.jsonMapper(new JavalinGson()));
        var routes = app.unsafe.routes;

        new GmHandler().register(routes);
        new GmAuthHandler(options.sessionHours, options.ownerUsername, options.ownerPassword)
                .register(routes);
        new GmUsersHandler().register(routes);
        new GmQuickHandler().register(routes);
        new GmCatalogHandler().register(routes);

        try {
            app.start(options.bindAddress, options.bindPort);
        } catch (Exception exception) {
            Grasscutter.getLogger()
                    .error(
                            "服务入口启动失败（{}:{}）：{}",
                            options.bindAddress,
                            options.bindPort,
                            exception.getMessage());
            return;
        }

        javalin = app;
        banner(options);
    }

    public static void stop() {
        var app = javalin;
        javalin = null;
        if (app == null) return;
        try {
            app.stop();
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("服务入口关闭异常：{}", exception.getMessage());
        }
    }

    private static void banner(Gm options) {
        var logger = Grasscutter.getLogger();
        String host = displayHost(options);

        logger.info("==========================================================");
        logger.info(" 服务入口已启动：http://{}:{}/gm", host, options.bindPort);
        logger.info(" 账号在页面内用游戏 UID 接收邮件验证码后注册，默认为玩家权限。");
        if (options.ownerUid > 0) {
            logger.info(" UID {} 的账号注册后自动获得全部权限。", options.ownerUid);
        }
        if (isWildcard(options.bindAddress)) {
            logger.info(" 提示：监听所有网卡，请用防火墙限制 {} 端口的来源。", options.bindPort);
        }
        logger.info("==========================================================");
    }

    /** 0.0.0.0 is not something you can paste into a browser; show the configured access address. */
    private static String displayHost(Gm options) {
        if (!isWildcard(options.bindAddress)) return options.bindAddress;

        var access = HTTP_INFO.accessAddress;
        return access == null || access.isBlank() ? "127.0.0.1" : access;
    }

    private static boolean isWildcard(String address) {
        return address == null || address.isBlank() || address.equals("0.0.0.0");
    }
}
