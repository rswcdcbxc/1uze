package emu.grasscutter.server.http;

import static emu.grasscutter.config.Configuration.*;
import static emu.grasscutter.utils.lang.Language.translate;

import emu.grasscutter.BuildConfig;
import emu.grasscutter.GameConstants;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.Grasscutter.ServerDebugMode;
import emu.grasscutter.utils.FileUtils;
import io.javalin.Javalin;
import io.javalin.config.RoutesConfig;
import io.javalin.http.ContentType;
import io.javalin.json.JavalinGson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.ssl.SslContextFactory;

public final class HttpServer {
    private final Javalin javalin;

    public HttpServer() {

        if (Grasscutter.getRunMode() == Grasscutter.ServerRunMode.GAME_ONLY) {
            this.javalin = null;
            return;
        }

        this.javalin =
                Javalin.create(config -> {

                    // Javalin 7 owns the Jetty server; the listening socket (including TLS) is
                    // supplied as a connector so the same bind/keystore logic still applies.
                    config.jetty.addConnector((server, httpConfiguration) -> {
                        var connector = createConnector(server);
                        connector.setPort(HTTP_INFO.bindPort);
                        connector.setHost(HTTP_INFO.bindAddress);
                        return connector;
                    });

                    if (HTTP_ENCRYPTION.useEncryption) config.bundledPlugins.enableSslRedirects();

                    if (HTTP_POLICIES.cors.enabled) {
                        var allowedOrigins = HTTP_POLICIES.cors.allowedOrigins;
                        config.bundledPlugins.enableCors(cors ->
                                cors.addRule(corsRule -> {
                                    if (allowedOrigins.length > 0) {
                                        if (Arrays.asList(allowedOrigins).contains("*"))
                                            corsRule.anyHost();
                                        else
                                            for (var origin : allowedOrigins)
                                                corsRule.allowHost(origin);
                                    } else corsRule.anyHost();
                                }));
                    }

                    if (DISPATCH_INFO.logRequests == ServerDebugMode.ALL)
                        config.bundledPlugins.enableDevLogging();

                    config.routes.exception(
                            Exception.class,
                            (exception, ctx) -> {
                                ctx.status(500)
                                        .result(
                                                "Internal server error. %s"
                                                        .formatted(exception.getMessage()));
                                Grasscutter.getLogger()
                                        .debug(
                                                "Exception thrown: " + exception.getMessage(),
                                                exception);
                            });

                    config.jsonMapper(new JavalinGson());
                });
    }

    private static ServerConnector createConnector(Server server) {
        if (!HTTP_ENCRYPTION.useEncryption) return new ServerConnector(server);

        var sslContextFactory = new SslContextFactory.Server();
        var keystoreFile = new File(HTTP_ENCRYPTION.keystore);

        if (!keystoreFile.exists()) {
            HTTP_ENCRYPTION.useEncryption = false;
            HTTP_ENCRYPTION.useInRouting = false;

            Grasscutter.getLogger().warn(translate("messages.dispatch.keystore.no_keystore_error"));
            return new ServerConnector(server);
        }

        try {
            sslContextFactory.setKeyStorePath(keystoreFile.getPath());
            sslContextFactory.setKeyStorePassword(HTTP_ENCRYPTION.keystorePassword);
        } catch (Exception ignored) {
            Grasscutter.getLogger().warn(translate("messages.dispatch.keystore.password_error"));

            try {
                sslContextFactory.setKeyStorePath(keystoreFile.getPath());
                sslContextFactory.setKeyStorePassword("123456");
                sslContextFactory.setSniRequired(false);

                Grasscutter.getLogger()
                        .warn(translate("messages.dispatch.keystore.default_password"));
            } catch (Exception exception) {
                Grasscutter.getLogger()
                        .warn(translate("messages.dispatch.keystore.general_error"), exception);
            }
        }

        return new ServerConnector(server, sslContextFactory);
    }

    public Javalin getHandle() {
        return this.javalin;
    }

    @SuppressWarnings("UnusedReturnValue")
    public HttpServer addRouter(Class<? extends Router> router, Object... args) {

        var types = new Class<?>[args.length];
        for (var argument : args) types[args.length - 1] = argument.getClass();

        try {
            var constructor = router.getDeclaredConstructor(types);
            var routerInstance = constructor.newInstance(args);
            // Javalin 7 keeps the router live, so plugins may still register routes here
            // even when they are enabled after the server has started.
            routerInstance.applyRoutes(this.javalin.unsafe.routes);
        } catch (Exception exception) {
            Grasscutter.getLogger().warn(translate("messages.dispatch.router_error"), exception);
        }
        return this;
    }

    public void start() throws UnsupportedEncodingException {

        if (HTTP_INFO.bindAddress.isEmpty()) {
            this.javalin.start(HTTP_INFO.bindPort);
        } else {
            this.javalin.start(HTTP_INFO.bindAddress, HTTP_INFO.bindPort);
        }

        Grasscutter.getLogger()
                .info(
                        translate(
                                "messages.dispatch.address_bind",
                                HTTP_INFO.accessAddress,
                                this.javalin.port()));
    }

    public static class DefaultRequestRouter implements Router {
        /** The landing page bundled in the jar; placeholders are filled in per request. */
        private static final String WELCOME_RESOURCE = "/html/welcome.html";

        /**
         * The page served at {@code /} when the configured static index file is absent: the bundled
         * welcome page with the translated greeting, the game version and the build hash filled in.
         *
         * <p>Falls back to a bare greeting rather than a 500 if the resource is missing from the jar,
         * because this route is what people see when they check whether the server is up.
         */
        private static String welcomePage() {
            String greeting = translate("messages.status.welcome");
            try (var stream = FileUtils.readResourceAsStream(WELCOME_RESOURCE)) {
                if (stream == null) throw new FileNotFoundException(WELCOME_RESOURCE);
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                        .replace("{{welcome}}", greeting)
                        .replace("{{version}}", GameConstants.VERSION)
                        .replace("{{build}}", BuildConfig.GIT_HASH);
            } catch (Exception exception) {
                Grasscutter.getLogger().warn("Welcome page is missing from the jar.", exception);
                return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body>"
                        + greeting
                        + "</body></html>";
            }
        }

        @Override
        public void applyRoutes(RoutesConfig routes) {
            routes.get(
                    "/",
                    ctx -> {
                        File file = new File(HTTP_STATIC_FILES.indexFile);
                        if (!file.exists()) {
                            ctx.contentType("text/html; charset=UTF-8");
                            ctx.result(welcomePage());
                        } else {
                            var filePath = file.getPath();
                            ContentType fromExtension =
                                    ContentType.contentTypeByExtension(
                                            filePath.substring(filePath.lastIndexOf(".") + 1));
                            ctx.contentType(
                                    fromExtension != null ? fromExtension : ContentType.TEXT_HTML);
                            ctx.result(FileUtils.read(filePath));
                        }
                    });
        }
    }

    public static class UnhandledRequestRouter implements Router {
        @Override
        public void applyRoutes(RoutesConfig routes) {
            routes.error(
                    404,
                    ctx -> {
                        ctx.status(200);
                        ctx.contentType(ContentType.APPLICATION_JSON);
                        ctx.result("{\"retcode\":0,\"message\":\"OK\",\"data\":{}}");
                    });
        }
    }
}
