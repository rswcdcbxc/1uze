package emu.grasscutter.server.http.gm;

import static emu.grasscutter.config.Configuration.ACCOUNT;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import emu.grasscutter.GameConstants;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.CommandOutputCapture;
import emu.grasscutter.database.DatabaseHelper;
import emu.grasscutter.game.Account;
import emu.grasscutter.game.mail.Mail;
import emu.grasscutter.game.player.Player;
import emu.grasscutter.utils.FileUtils;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * The staff-facing modules: the page itself, server overview, player search, the command box and
 * mail.
 *
 * <p>Every route is gated by the permission it needs, and the caller is resolved once per request
 * by {@link GmSecurity}. The quick-command module lives in {@link GmQuickHandler}, account
 * management in {@link GmUsersHandler}.
 */
public final class GmHandler {
    private static final String PAGE_RESOURCE = "/html/gm.html";
    private static final int MAX_RESULTS = 50;

    public void register(RoutesConfig routes) {
        routes.get("/gm", this::page);
        routes.get("/gm/assets/gm.css", ctx -> asset(ctx, "/html/gm.css", "text/css; charset=UTF-8"));
        routes.get(
                "/gm/assets/gm.js",
                ctx -> asset(ctx, "/html/gm.js", "application/javascript; charset=UTF-8"));
        routes.get("/gm/api/overview", this::overview);
        routes.get("/gm/api/players", this::players);
        routes.get("/gm/api/players/{uid}", this::player);
        routes.post("/gm/api/command", this::command);
        routes.post("/gm/api/mail", this::mail);
    }

    // ------------------------------------------------------------------ page

    private void page(Context ctx) {
        asset(ctx, PAGE_RESOURCE, "text/html; charset=UTF-8");
    }

    private static void asset(Context ctx, String resource, String contentType) {
        try (var stream = FileUtils.readResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("missing " + resource);
            ctx.contentType(contentType);
            ctx.result(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception exception) {
            ctx.status(500).result("GM panel asset is missing from the jar: " + resource);
        }
    }

    // -------------------------------------------------------------- overview

    private void overview(Context ctx) {
        var me = GmSecurity.authenticate(ctx);
        if (me == null) return;

        var gameServer = Grasscutter.getGameServer();
        var online =
                gameServer == null || gameServer.getPlayers() == null
                        ? 0
                        : gameServer.getPlayers().size();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("version", GameConstants.VERSION);
        body.put("online", online);
        body.put("maxPlayers", ACCOUNT.maxPlayer);
        body.put("serverTime", System.currentTimeMillis());
        body.put("accounts", GmUserStore.count());
        body.put("myRole", me.role().name());
        GmJson.write(ctx, 200, body);
    }

    // --------------------------------------------------------------- players

    private void players(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.PLAYERS);
        if (me == null) return;

        var rawQuery = ctx.queryParam("q");
        final var needle = rawQuery == null ? "" : rawQuery.trim().toLowerCase();

        var rows = new ArrayList<Map<String, Object>>();
        var seen = new LinkedHashSet<Integer>();

        var gameServer = Grasscutter.getGameServer();
        if (gameServer != null && gameServer.getPlayers() != null) {
            gameServer.getPlayers().values().stream()
                    .filter(
                            player ->
                                    needle.isEmpty()
                                            || String.valueOf(player.getUid()).contains(needle)
                                            || (player.getNickname() != null
                                                    && player.getNickname()
                                                            .toLowerCase()
                                                            .contains(needle)))
                    .sorted(Comparator.comparingInt(Player::getUid))
                    .limit(MAX_RESULTS)
                    .forEach(
                            player -> {
                                rows.add(summary(player, true));
                                seen.add(player.getUid());
                            });
        }

        var uid = GmJson.parseInt(needle);
        if (uid != null && !seen.contains(uid) && rows.size() < MAX_RESULTS) {
            try {
                var stored = DatabaseHelper.getPlayerByUid(uid);
                if (stored != null) rows.add(summary(stored, false));
            } catch (Exception exception) {
                // A player document this build cannot decode must not take the whole search down.
                Grasscutter.getLogger().warn("GM 面板: 读取玩家 {} 失败", uid, exception);
            }
        }

        GmJson.write(ctx, 200, Map.of("players", rows));
    }

    private void player(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.PLAYERS);
        if (me == null) return;

        var uid = GmJson.parseInt(ctx.pathParam("uid"));
        if (uid == null) {
            GmJson.error(ctx, 400, "UID 必须是数字。");
            return;
        }

        Player stored;
        try {
            stored = DatabaseHelper.getPlayerByUid(uid);
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板: 读取玩家 {} 失败", uid, exception);
            GmJson.error(ctx, 500, "读取玩家数据失败：" + exception.getMessage());
            return;
        }

        var resolved = resolve(uid, stored);
        if (resolved == null) {
            // 400, not 404: the server installs a 404 handler that answers the game client with
            // {"retcode":0,...} and status 200, which would hide the error from the panel.
            GmJson.error(ctx, 400, "没有找到该 UID 的玩家。");
            return;
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("uid", resolved.getUid());
        detail.put("nickname", nullToEmpty(resolved.getNickname()));
        detail.put("level", resolved.getLevel());
        detail.put("worldLevel", resolved.getWorldLevel());
        detail.put("signature", nullToEmpty(resolved.getSignature()));
        detail.put("online", resolved.isOnline());
        detail.put("account", account(resolved));
        GmJson.write(ctx, 200, detail);
    }

    private static Map<String, Object> summary(Player player, boolean online) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("uid", player.getUid());
        row.put("nickname", nullToEmpty(player.getNickname()));
        row.put("level", player.getLevel());
        row.put("worldLevel", player.getWorldLevel());
        row.put("online", online);
        return row;
    }

    private static Map<String, Object> account(Player player) {
        Account account;
        try {
            account = player.getAccount();
        } catch (Exception ignored) {
            account = null;
        }
        if (account == null) return Map.of();

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("username", nullToEmpty(account.getUsername()));
        row.put("banned", account.isBanned());
        row.put("banReason", nullToEmpty(account.getBanReason()));
        row.put("banEndTime", account.getBanEndTime());
        return row;
    }

    // --------------------------------------------------------------- command

    private void command(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.COMMAND);
        if (me == null) return;

        var command = GmJson.field(ctx, "command");
        if (command == null || command.isBlank()) {
            GmJson.error(ctx, 400, "没有输入命令。");
            return;
        }

        var line = command.trim();
        if (line.startsWith("/")) line = line.substring(1);

        var uid = GmJson.intField(ctx, "uid");
        if (uid != null && uid > 0 && !line.startsWith("@")) line = "@" + uid + " " + line;

        Grasscutter.getLogger().info("GM 面板: {} 执行命令 {}", me.username(), line);
        final var executed = line;
        List<String> output;
        try {
            output =
                    CommandOutputCapture.capture(
                            () -> Grasscutter.getCommandMap().invoke(null, null, executed));
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板: 命令执行失败 {}", executed, exception);
            GmJson.error(ctx, 500, String.valueOf(exception));
            return;
        }

        GmJson.write(ctx, 200, Map.of("output", output));
    }

    // ------------------------------------------------------------------ mail

    private void mail(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.MAIL);
        if (me == null) return;

        var title = GmJson.field(ctx, "title");
        var body = GmJson.field(ctx, "body");
        if (title == null || title.isBlank() || body == null || body.isBlank()) {
            GmJson.error(ctx, 400, "标题和正文都不能为空。");
            return;
        }

        var sender = GmJson.field(ctx, "sender");
        var attachments = attachments(ctx);
        var uid = GmJson.intField(ctx, "uid");

        var sent = 0;
        if (uid == null || uid <= 0) {
            for (var stored : DatabaseHelper.getByGameClass(Player.class).toList()) {
                resolve(stored.getUid(), stored).sendMail(newMail(title, body, sender, attachments));
                sent++;
            }
        } else {
            var stored = DatabaseHelper.getPlayerByUid(uid);
            if (stored == null) {
                GmJson.error(ctx, 400, "没有找到该 UID 的玩家。");
                return;
            }
            resolve(uid, stored).sendMail(newMail(title, body, sender, attachments));
            sent = 1;
        }

        Grasscutter.getLogger()
                .info(
                        "GM 面板: {} 发邮件给 {}：{}",
                        me.username(),
                        sent == 1 ? uid : "全服",
                        title);
        GmJson.write(ctx, 200, Map.of("sent", sent));
    }

    private record Attachment(int itemId, int count, int level) {}

    private static Mail newMail(
            String title, String body, String sender, List<Attachment> attachments) {
        var mail = new Mail();
        mail.mailContent.title = title;
        mail.mailContent.content = body;
        if (sender != null && !sender.isBlank()) mail.mailContent.sender = sender;
        for (var attachment : attachments) {
            mail.itemList.add(
                    new Mail.MailItem(attachment.itemId(), attachment.count(), attachment.level()));
        }
        return mail;
    }

    private static List<Attachment> attachments(Context ctx) {
        var result = new ArrayList<Attachment>();
        try {
            var root = JsonParser.parseString(ctx.body()).getAsJsonObject();
            JsonElement items = root.get("items");
            if (items == null || !items.isJsonArray()) return result;

            for (var element : items.getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                var item = element.getAsJsonObject();
                var id = jsonInt(item.get("id"));
                var count = jsonInt(item.get("count"));
                var level = jsonInt(item.get("level"));
                if (id == null || count == null || id <= 0 || count <= 0) continue;
                result.add(new Attachment(id, count, level == null || level <= 0 ? 1 : level));
            }
        } catch (Exception ignored) {
            // No items array, or malformed JSON: send the mail without attachments.
        }
        return result;
    }

    // ----------------------------------------------------------------- utils

    private static Player resolve(int uid, Player stored) {
        var gameServer = Grasscutter.getGameServer();
        var online = gameServer == null ? null : gameServer.getPlayerByUid(uid, false);
        return online != null ? online : stored;
    }

    private static Integer jsonInt(JsonElement element) {
        try {
            return element == null || element.isJsonNull() ? null : element.getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
