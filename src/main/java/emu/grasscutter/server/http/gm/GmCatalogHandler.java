package emu.grasscutter.server.http.gm;

import emu.grasscutter.Grasscutter;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Catalogue search and command composition for the builder, staff only. */
public final class GmCatalogHandler {
    public void register(RoutesConfig routes) {
        routes.get("/gm/api/templates", this::templates);
        routes.get("/gm/api/catalog/{kind}", this::search);
        routes.post("/gm/api/builder/build", this::build);
    }

    private void templates(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.QUICK_MANAGE);
        if (me == null) return;

        var templates = new ArrayList<Map<String, Object>>();
        for (var template : GmCatalog.templates()) {
            var fields = new ArrayList<Map<String, Object>>();
            for (var field : template.fields()) {
                var view = new LinkedHashMap<String, Object>();
                view.put("key", field.key());
                view.put("label", field.label());
                view.put("type", field.type());
                view.put("required", field.required());
                view.put("catalog", field.catalog() == null ? "" : field.catalog());
                view.put("placeholder", field.placeholder() == null ? "" : field.placeholder());
                view.putAll(extraOptions(field));
                fields.add(view);
            }

            var view = new LinkedHashMap<String, Object>();
            view.put("id", template.id());
            view.put("group", template.group());
            view.put("name", template.name());
            view.put("description", template.description());
            view.put("command", template.command());
            view.put("fields", fields);
            templates.add(view);
        }

        GmJson.write(ctx, 200, Map.of("groups", GmCatalog.groups(), "templates", templates));
    }

    /** default/min/max/options, only when the template declares them. */
    private static Map<String, Object> extraOptions(GmCatalog.TemplateField field) {
        var extras = new LinkedHashMap<String, Object>();
        var raw = field.raw();
        if (raw.has("default")) extras.put("default", raw.get("default").getAsJsonPrimitive().getAsString());
        if (raw.has("min")) extras.put("min", raw.get("min").getAsLong());
        if (raw.has("max")) extras.put("max", raw.get("max").getAsLong());
        if (raw.has("options")) {
            var options = new ArrayList<Map<String, String>>();
            for (var option : raw.getAsJsonArray("options")) {
                var object = option.getAsJsonObject();
                options.add(
                        Map.of(
                                "value", object.get("value").getAsString(),
                                "label", object.get("label").getAsString()));
            }
            extras.put("options", options);
        }
        return extras;
    }

    private void search(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.QUICK_MANAGE);
        if (me == null) return;

        var kind = ctx.pathParam("kind");
        var query = ctx.queryParam("q");
        var limit = GmJson.parseInt(ctx.queryParam("limit"));

        var entries = GmCatalog.search(kind, query, limit == null ? 30 : limit);
        var view = new ArrayList<Map<String, Object>>();
        for (var entry : entries) {
            view.add(
                    Map.of(
                            "id", entry.id(),
                            "name", entry.name(),
                            "type", entry.type() == null ? "" : entry.type()));
        }

        GmJson.write(ctx, 200, Map.of("entries", view));
    }

    private void build(Context ctx) {
        var me = GmSecurity.require(ctx, GmPermission.QUICK_MANAGE);
        if (me == null) return;

        var templateId = GmJson.field(ctx, "templateId");
        var values = values(ctx);

        try {
            var command = GmCatalog.build(templateId, values);
            GmJson.write(ctx, 200, Map.of("command", command));
        } catch (GmException exception) {
            GmJson.error(ctx, exception.status(), exception.getMessage());
        } catch (Exception exception) {
            Grasscutter.getLogger().warn("GM 面板: 生成命令失败", exception);
            GmJson.error(ctx, 500, "生成命令失败。");
        }
    }

    private static Map<String, String> values(Context ctx) {
        var result = new LinkedHashMap<String, String>();
        try {
            var element =
                    com.google.gson.JsonParser.parseString(ctx.body())
                            .getAsJsonObject()
                            .get("values");
            if (element == null || !element.isJsonObject()) return result;

            for (var entry : element.getAsJsonObject().entrySet()) {
                var value = entry.getValue();
                result.put(entry.getKey(), value.isJsonNull() ? "" : value.getAsString());
            }
        } catch (Exception ignored) {
            // No values object: every field is treated as empty and validation will say so.
        }
        return result;
    }
}
