package emu.grasscutter.server.http.gm;

import com.google.gson.JsonParser;
import emu.grasscutter.utils.JsonUtils;
import io.javalin.http.Context;

/** The small JSON helpers every GM route shares. */
public final class GmJson {
    private GmJson() {}

    public static void write(Context ctx, int status, Object body) {
        ctx.status(status);
        ctx.contentType("application/json; charset=UTF-8");
        ctx.result(JsonUtils.encode(body));
    }

    public static void error(Context ctx, int status, String message) {
        write(ctx, status, java.util.Map.of("error", message));
    }

    /** A string field of the JSON request body, or null. */
    public static String field(Context ctx, String name) {
        try {
            var element = JsonParser.parseString(ctx.body()).getAsJsonObject().get(name);
            if (element == null || element.isJsonNull()) return null;
            return element.getAsString();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static Integer intField(Context ctx, String name) {
        try {
            var element = JsonParser.parseString(ctx.body()).getAsJsonObject().get(name);
            if (element == null || element.isJsonNull()) return null;
            return element.getAsInt();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static Boolean boolField(Context ctx, String name) {
        try {
            var element = JsonParser.parseString(ctx.body()).getAsJsonObject().get(name);
            if (element == null || element.isJsonNull()) return null;
            return element.getAsBoolean();
        } catch (Exception ignored) {
            return null;
        }
    }

    public static Integer parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Exception ignored) {
            return null;
        }
    }
}
