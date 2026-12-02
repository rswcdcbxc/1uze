package emu.grasscutter.server.http.gm;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import emu.grasscutter.Grasscutter;
import emu.grasscutter.data.GameData;
import emu.grasscutter.game.inventory.ItemType;
import emu.grasscutter.utils.FileUtils;
import emu.grasscutter.utils.lang.Language;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * The data behind the command builder: searchable catalogues plus the command templates.
 *
 * <p>Templates live in {@code /gm/command-templates.json} and are composed here rather than in the
 * browser, so there is one implementation of "what does this form produce" and the saved quick
 * command is exactly the string the preview showed.
 */
public final class GmCatalog {
    private static final Pattern PLACEHOLDER = Pattern.compile("^\\{([a-zA-Z0-9_]+)}$");
    private static final int DEFAULT_LIMIT = 30;
    private static final String TEMPLATE_RESOURCE = "/gm/command-templates.json";

    /** One search result: {@code type} is the item type or the avatar quality, for the UI badge. */
    public record Entry(int id, String name, String type) {}

    public record TemplateField(
            String key,
            String label,
            String type,
            boolean required,
            String catalog,
            String placeholder,
            JsonObject raw) {}

    public record Template(
            String id,
            String group,
            String name,
            String description,
            String command,
            List<TemplateField> fields) {}

    private static volatile List<Entry> items;
    private static volatile List<Entry> weapons;
    private static volatile List<Entry> artifacts;
    private static volatile List<Entry> avatars;
    private static volatile List<Entry> monsters;
    private static volatile List<Template> templates;
    private static volatile List<String> groups;

    private GmCatalog() {}

    // ---------------------------------------------------------------- search

    public static List<Entry> search(String catalog, String query, int limit) {
        var all = all(catalog);
        if (all == null) return List.of();

        var needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        var max = limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, 200);

        var result = new ArrayList<Entry>(max);
        if (needle.isEmpty()) {
            result.addAll(all.subList(0, Math.min(max, all.size())));
            return result;
        }

        for (var entry : all) {
            if (String.valueOf(entry.id()).startsWith(needle)
                    || entry.name().toLowerCase(Locale.ROOT).contains(needle)) {
                result.add(entry);
                if (result.size() >= max) break;
            }
        }
        return result;
    }

    private static List<Entry> all(String catalog) {
        return switch (catalog == null ? "" : catalog) {
            case "items" -> items == null
                    ? items = buildItems(ItemType.ITEM_MATERIAL, ItemType.ITEM_VIRTUAL)
                    : items;
            case "weapons" -> weapons == null ? weapons = buildItems(ItemType.ITEM_WEAPON) : weapons;
            case "artifacts" -> artifacts == null ? artifacts = buildItems(ItemType.ITEM_RELIQUARY) : artifacts;
            case "avatars" -> avatars == null ? avatars = buildAvatars() : avatars;
            case "monsters" -> monsters == null ? monsters = buildMonsters() : monsters;
            default -> null;
        };
    }

    /** Currency and a few staples whose text-map entries are missing in this resource pack. */
    private static final Map<Integer, String> NAME_OVERRIDES =
            Map.of(
                    201, "原石",
                    202, "摩拉",
                    203, "创世结晶",
                    223, "纠缠之缘",
                    224, "相遇之缘",
                    100086, "大英雄的经验");

    private static List<Entry> buildItems(ItemType... types) {
        var accepted = java.util.Set.of(types);
        var result = new ArrayList<Entry>();
        if (GameData.getItemDataMap() == null) return result;

        for (var data : GameData.getItemDataMap().values()) {
            if (data == null || !accepted.contains(data.getItemType())) continue;

            var override = NAME_OVERRIDES.get(data.getId());
            var name = override != null ? override : text(data.getNameTextMapHash());
            if (name.isBlank()) continue;
            result.add(new Entry(data.getId(), name, data.getItemType().name().replace("ITEM_", "")));
        }

        result.sort(Comparator.comparingInt(Entry::id));
        return result;
    }

    private static List<Entry> buildAvatars() {
        var result = new ArrayList<Entry>();
        if (GameData.getAvatarDataMap() == null) return result;

        for (var data : GameData.getAvatarDataMap().values()) {
            if (data == null) continue;
            var name = text(data.getNameTextMapHash());
            if (name.isBlank()) continue;
            result.add(new Entry(data.getId(), name, data.getQualityType()));
        }

        result.sort(Comparator.comparingInt(Entry::id));
        return result;
    }

    private static List<Entry> buildMonsters() {
        var result = new ArrayList<Entry>();
        if (GameData.getMonsterDataMap() == null) return result;

        for (var data : GameData.getMonsterDataMap().values()) {
            if (data == null) continue;
            var name = text(data.getNameTextMapHash());
            if (name.isBlank()) continue;
            result.add(new Entry(data.getId(), name, ""));
        }

        result.sort(Comparator.comparingInt(Entry::id));
        return result;
    }

    // ------------------------------------------------------------- templates

    public static List<Template> templates() {
        if (templates == null) loadTemplates();
        return templates;
    }

    public static List<String> groups() {
        if (groups == null) loadTemplates();
        return groups;
    }

    /** The template with this id, or null. */
    public static Template template(String id) {
        for (var template : templates()) {
            if (template.id().equals(id)) return template;
        }
        return null;
    }

    private static synchronized void loadTemplates() {
        if (templates != null) return;

        var parsed = new ArrayList<Template>();
        var parsedGroups = new ArrayList<String>();
        try (var stream = FileUtils.readResourceAsStream(TEMPLATE_RESOURCE)) {
            if (stream == null) throw new IllegalStateException("missing " + TEMPLATE_RESOURCE);

            var root =
                    JsonParser.parseString(
                                    new String(stream.readAllBytes(), StandardCharsets.UTF_8))
                            .getAsJsonObject();

            for (var group : root.getAsJsonArray("groups")) {
                parsedGroups.add(group.getAsString());
            }

            for (var element : root.getAsJsonArray("templates")) {
                var object = element.getAsJsonObject();
                var fields = new ArrayList<TemplateField>();

                if (object.has("fields")) {
                    for (var fieldElement : object.getAsJsonArray("fields")) {
                        var field = fieldElement.getAsJsonObject();
                        fields.add(
                                new TemplateField(
                                        field.get("key").getAsString(),
                                        field.has("label")
                                                ? field.get("label").getAsString()
                                                : field.get("key").getAsString(),
                                        field.has("type") ? field.get("type").getAsString() : "text",
                                        field.has("required") && field.get("required").getAsBoolean(),
                                        field.has("catalog") ? field.get("catalog").getAsString() : null,
                                        field.has("placeholder")
                                                ? field.get("placeholder").getAsString()
                                                : null,
                                        field));
                    }
                }

                parsed.add(
                        new Template(
                                object.get("id").getAsString(),
                                object.get("group").getAsString(),
                                object.get("name").getAsString(),
                                object.has("description")
                                        ? object.get("description").getAsString()
                                        : "",
                                object.get("template").getAsString(),
                                List.copyOf(fields)));
            }
        } catch (Exception exception) {
            Grasscutter.getLogger().error("GM 面板: 无法加载命令模板", exception);
        }

        templates = List.copyOf(parsed);
        groups = List.copyOf(parsedGroups);
    }

    // ---------------------------------------------------------------- build

    /**
     * Composes the command for a template from user-supplied values.
     *
     * @throws GmException when a value is missing, malformed, or could escape into a selector
     */
    public static String build(String templateId, Map<String, String> values) {
        var template = template(templateId);
        if (template == null) throw new GmException(400, "未知的命令模板。");

        var normalized = new LinkedHashMap<String, String>();
        for (var field : template.fields()) {
            var raw = values == null ? null : values.get(field.key());
            var value = raw == null ? "" : raw.trim();
            normalized.put(field.key(), value);

            if (value.isEmpty()) {
                if (field.required()) {
                    throw new GmException(400, "请填写「" + field.label() + "」。");
                }
                continue;
            }

            validate(field, value, normalized);
        }

        var tokens = template.command().split(" ");
        var output = new ArrayList<String>(tokens.length);
        for (var token : tokens) {
            var matcher = PLACEHOLDER.matcher(token);
            if (!matcher.matches()) {
                output.add(token);
                continue;
            }

            var value = normalized.get(matcher.group(1));
            if (value == null || value.isEmpty()) continue;
            output.add(value);
        }

        var command = String.join(" ", output).trim();
        if (command.isEmpty()) throw new GmException(400, "生成的命令为空。");
        return command;
    }

    private static void validate(TemplateField field, String value, Map<String, String> normalized) {
        // '@' is the dispatcher's target selector. A value carrying one could retarget the command
        // at another player, which a quick command must never do.
        if (value.indexOf('@') >= 0) {
            throw new GmException(400, "「" + field.label() + "」不能包含 @。");
        }
        // A leading dash starts an option for the command parser. Numbers are exempt: coordinates
        // and end times are legitimately negative.
        if (!"number".equals(field.type()) && value.startsWith("-")) {
            throw new GmException(400, "「" + field.label() + "」不能以 - 开头。");
        }
        if (value.contains("\n") || value.contains("\r")) {
            throw new GmException(400, "「" + field.label() + "」不能换行。");
        }

        switch (field.type()) {
            case "number" -> normalizeNumber(field, value, normalized);
            case "select" -> {
                var allowed = new ArrayList<String>();
                if (field.raw().has("options")) {
                    for (var option : field.raw().getAsJsonArray("options")) {
                        allowed.add(option.getAsJsonObject().get("value").getAsString());
                    }
                }
                if (!allowed.contains(value)) {
                    throw new GmException(400, "「" + field.label() + "」的取值不合法。");
                }
            }
            case "catalog" -> {
                try {
                    var id = Integer.parseInt(value);
                    if (id <= 0) throw new NumberFormatException();
                } catch (NumberFormatException ignored) {
                    throw new GmException(400, "「" + field.label() + "」必须是数字 ID。");
                }
            }
            default -> {
                // text: length guard only
                if (value.length() > 120) {
                    throw new GmException(400, "「" + field.label() + "」太长了。");
                }
            }
        }
    }

    private static void normalizeNumber(
            TemplateField field, String value, Map<String, String> normalized) {
        long number;
        try {
            number = Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            throw new GmException(400, "「" + field.label() + "」必须是整数。");
        }

        if (field.raw().has("min")) {
            var min = field.raw().get("min").getAsLong();
            if (number < min) throw new GmException(400, "「" + field.label() + "」不能小于 " + min + "。");
        }
        if (field.raw().has("max")) {
            var max = field.raw().get("max").getAsLong();
            if (number > max) throw new GmException(400, "「" + field.label() + "」不能大于 " + max + "。");
        }

        normalized.put(field.key(), Long.toString(number));
    }

    // ----------------------------------------------------------------- text

    private static String text(long hash) {
        try {
            var strings = Language.getTextMapKey(hash);
            if (strings == null) return "";

            // Index 0 is EN and is the one the server's own name index uses; other slots in this
            // resource pack hold "[EN] - ..." style debug prefixes or "[N/A] <hash>" placeholders.
            var name = strings.get(0);
            if (name == null) return "";

            name = name.trim();
            if (name.startsWith("[N/A]")) return "";
            name = name.replaceFirst("^\\[[A-Za-z]{2,3}\\]\\s*-\\s*", "");
            return name;
        } catch (Exception ignored) {
            return "";
        }
    }
}
