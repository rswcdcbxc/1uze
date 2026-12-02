package emu.grasscutter.server.http.gm;

import emu.grasscutter.Grasscutter;
import emu.grasscutter.command.CommandOutputCapture;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The quick-command list and its runner.
 *
 * <p>Players run an entry against the UID bound to their account. The target is prepended here and
 * a stored command may never contain {@code @} - with one line in one place, a quick command cannot
 * be used to act on somebody else's account.
 */
public final class GmQuickHandler {
    public void register(RoutesConfig routes) {
        routes.get("/gm/api/quick", this::list);
        routes.post("/gm/api/quick", this::create);
        routes.put("/gm/api/quick/{id}", this::update);
        routes.delete("/gm/api/quick/{id}", this::delete);
        routes.post("/gm/api/quick/{id}/run", this::run);
    }

    private void list(Context ctx) {
        var me = GmSecurity.authenticate(ctx);
        if (me == null) return;

        var canManage = me.has(GmPermission.QUICK_MANAGE);
        var commands =
                QuickCommandStore.all(!canManage).stream()
                        .map(QuickCommand::toView)
                        .toList();

        GmJson.write(ctx, 200, Map.of("commands", commands, "canManage", canManage));
    }

    private void create(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.QUICK_MANAGE);
        if (me == null) return;

        var command = read(ctx, new QuickCommand());
        if (command == null) return;

        command.createdBy = me.username();
        GmJson.write(ctx, 200, Map.of("command", QuickCommandStore.create(command).toView()));
    }

    private void update(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.QUICK_MANAGE);
        if (me == null) return;

        var found = QuickCommandStore.find(ctx.pathParam("id"));
        if (found.isEmpty()) {
            GmJson.error(ctx, 400, "快捷指令不存在。");
            return;
        }

        var command = read(ctx, found.get());
        if (command == null) return;

        QuickCommandStore.save(command);
        GmJson.write(ctx, 200, Map.of("command", command.toView()));
    }

    private void delete(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.QUICK_MANAGE);
        if (me == null) return;

        QuickCommandStore.delete(ctx.pathParam("id"));
        GmJson.write(ctx, 200, Map.of());
    }

    private void run(Context ctx) {
        var me = GmSecurity.authenticate(ctx);
        if (me == null) return;

        var found = QuickCommandStore.find(ctx.pathParam("id"));
        if (found.isEmpty() || !found.get().enabled) {
            GmJson.error(ctx, 400, "快捷指令不存在或已停用。");
            return;
        }

        var command = found.get().command;
        if (command == null || command.isBlank()) {
            GmJson.error(ctx, 400, "这条快捷指令是空的。");
            return;
        }
        if (command.indexOf('@') >= 0) {
            // Refuse rather than strip: a stored command with a selector was written by mistake and
            // silently rewriting it would run something nobody previewed.
            GmJson.error(ctx, 400, "快捷指令包含目标选择符，已拒绝执行。");
            return;
        }

        int targetUid;
        if (me.role() == GmRole.PLAYER) {
            if (me.uid() == null || me.uid() <= 0) {
                GmJson.error(ctx, 403, "账号没有绑定 UID，请联系管理员。");
                return;
            }
            targetUid = me.uid();
        } else {
            var requested = GmJson.intField(ctx, "uid");
            if (requested == null || requested <= 0) {
                GmJson.error(ctx, 400, "请指定目标 UID。");
                return;
            }
            targetUid = requested;
        }

        var line = "@" + targetUid + " " + command;
        Grasscutter.getLogger().info("GM 面板: {} 执行快捷指令 {}", me.username(), line);

        List<String> output;
        try {
            output =
                    CommandOutputCapture.capture(
                            () -> Grasscutter.getCommandMap().invoke(null, null, line));
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板: 快捷指令执行失败 {}", line, exception);
            GmJson.error(ctx, 500, String.valueOf(exception));
            return;
        }

        GmJson.write(ctx, 200, Map.of("output", output, "uid", targetUid));
    }

    /** Reads and validates the writable fields; null with a 400 already written. */
    private static QuickCommand read(Context ctx, QuickCommand command) {
        var name = GmJson.field(ctx, "name");
        var raw = GmJson.field(ctx, "command");
        var description = GmJson.field(ctx, "description");
        var order = GmJson.intField(ctx, "order");
        var enabled = GmJson.boolField(ctx, "enabled");

        if (name != null) name = name.trim();
        if (raw != null) raw = raw.trim();

        var problem = validate(name, raw);
        if (problem != null) {
            GmJson.error(ctx, 400, problem);
            return null;
        }

        if (name != null) command.name = name;
        if (raw != null) command.command = raw;
        if (description != null) command.description = description;
        if (order != null) command.order = order;
        if (enabled != null) command.enabled = enabled;

        if (command.name == null || command.name.isBlank()) {
            GmJson.error(ctx, 400, "请填写名称。");
            return null;
        }
        if (command.command == null || command.command.isBlank()) {
            GmJson.error(ctx, 400, "请填写命令。");
            return null;
        }

        return command;
    }

    private static String validate(String name, String command) {
        if (name != null) {
            if (name.isEmpty() || name.length() > 40) return "名称需为 1–40 个字符。";
        }
        if (command != null) {
            if (command.isEmpty() || command.length() > 200) return "命令需为 1–200 个字符。";
            if (command.indexOf('@') >= 0) return "命令里不能包含 @，目标由系统自动绑定。";
            if (command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0) return "命令不能换行。";
            if (command.startsWith("-")) return "命令不能以 - 开头。";
        }
        return null;
    }

    /** Exposed for the admin UI: the empty shape a new entry starts from. */
    static Map<String, Object> emptyView() {
        var view = new LinkedHashMap<String, Object>();
        view.put("id", "");
        view.put("name", "");
        view.put("command", "");
        view.put("description", "");
        view.put("enabled", true);
        return view;
    }
}
