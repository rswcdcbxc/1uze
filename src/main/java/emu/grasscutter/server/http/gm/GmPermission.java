package emu.grasscutter.server.http.gm;

import java.util.Locale;

/** A capability a web account can hold. Stored as the {@link #key()} string. */
public enum GmPermission {
    /** The quick-command page. Every registered account has this. */
    QUICK("quick"),
    /** Player search and player details. */
    PLAYERS("players"),
    /** Sending in-game mail. */
    MAIL("mail"),
    /** The raw command box. */
    COMMAND("command"),
    /** Creating and editing quick commands. */
    QUICK_MANAGE("quick.manage"),
    /** Managing web accounts: roles, permissions, disabling. */
    USERS("users");

    private final String key;

    GmPermission(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    /** The permission for {@code key}, or null when the name is unknown. */
    public static GmPermission byKey(String key) {
        if (key == null) return null;
        var normalized = key.trim().toLowerCase(Locale.ROOT);
        for (var permission : values()) {
            if (permission.key.equals(normalized)) return permission;
        }
        return null;
    }
}
