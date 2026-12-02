package emu.grasscutter.server.http.gm;

import static emu.grasscutter.config.Configuration.HTTP_INFO;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.config.ConfigContainer.Gm;
import io.javalin.Javalin;
import io.javalin.json.JavalinGson;
import java.security.SecureRandom;

/**
 * The GM panel's own HTTP listener, on {@code server.http.gm.bindPort}.
 *
 * <p>Keeping it off the dispatch port means the game-facing surface stays byte-for-byte what the
 * client expects, the panel can be firewalled on its own port, and a mistake in the panel cannot
 * take logins down with it.
 *
 * <p>The password is generated at every start and printed to the console. Nothing is written to
 * config.json, so a copy of the config does not carry administrator access, and a password seen in
 * a stream or a screenshot is worthless after the next restart.
 */
public final class GmServer {
    private static final SecureRandom RANDOM = new SecureRandom();

    /** No 0/O/1/I/l: the password is read off a terminal and typed into a browser. */
    private static final char[] ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".toCharArray();

    private static volatile Javalin javalin;

    private GmServer() {}

    /** Starts the listener when enabled; a no-op otherwise. */
    public static void start() {
        var options = HTTP_INFO.gm;
        if (!options.enabled) return;

        if (javalin != null) return;

        // A configured password wins; otherwise every start gets a fresh one that only lives in
        // memory, so nothing on disk carries administrator access.
        var fixedPassword = options.effectivePassword();
        var generatedPassword = fixedPassword == null ? randomPassword(20) : null;
        var password = fixedPassword != null ? fixedPassword : generatedPassword;

        var app = Javalin.create(config -> config.jsonMapper(new JavalinGson()));
        var routes = app.unsafe.routes;

        // The page and the staff modules, then login/registration, then the player-facing
        // quick-command routes and the builder's catalogue.
        new GmHandler().register(routes);
        new GmAuthHandler(password, options.sessionHours).register(routes);
        new GmUsersHandler().register(routes);
        new GmQuickHandler().register(routes);
        new GmCatalogHandler().register(routes);

        try {
            app.start(options.bindAddress, options.bindPort);
        } catch (Exception exception) {
            Grasscutter.getLogger()
                    .error(
                            "GM 面板启动失败（{}:{}）：{}",
                            options.bindAddress,
                            options.bindPort,
                            exception.getMessage());
            return;
        }

        javalin = app;
        banner(options, generatedPassword);
    }

    public static void stop() {
        var app = javalin;
        javalin = null;
        if (app == null) return;
        try {
            app.stop();
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板关闭异常：{}", exception.getMessage());
        }
    }

    private static void banner(Gm options, String generatedPassword) {
        String host = displayHost(options);
        var logger = Grasscutter.getLogger();

        logger.info("==========================================================");
        logger.info(" GM 面板已启动：http://{}:{}/gm", host, options.bindPort);
        if (generatedPassword == null) {
            logger.info(" 使用 config.json 中的固定密码（server.http.gm.password）。");
        } else {
            logger.info(" 本次随机密码：{}", generatedPassword);
            logger.info(" 密码每次启动都会重新生成，重启后旧密码立即失效。");
        }
        if (isWildcard(options.bindAddress)) {
            logger.info(
                    " 提示：面板监听所有网卡，请用防火墙/安全组限制 {} 端口的来源 IP。",
                    options.bindPort);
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

    private static String randomPassword(int length) {
        var characters = new char[length];
        for (var index = 0; index < length; index++) {
            characters[index] = ALPHABET[RANDOM.nextInt(ALPHABET.length)];
        }
        return new String(characters);
    }
}
