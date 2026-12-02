package emu.grasscutter.server.http.gm;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** The three account tiers. A role is a default permission set, not a hard cap. */
public enum GmRole {
    /** Registered players: quick commands only. */
    PLAYER(EnumSet.of(GmPermission.QUICK)),
    /** Trusted staff: every module except account management. */
    ADMIN(
            EnumSet.of(
                    GmPermission.QUICK,
                    GmPermission.PLAYERS,
                    GmPermission.MAIL,
                    GmPermission.COMMAND,
                    GmPermission.QUICK_MANAGE)),
    /** The console owner: everything, including account management. */
    OWNER(EnumSet.allOf(GmPermission.class));

    private final Set<GmPermission> defaults;

    GmRole(Set<GmPermission> defaults) {
        this.defaults = defaults;
    }

    public Set<GmPermission> defaults() {
        return defaults;
    }

    /** Never null: an unknown or missing role is treated as the least privileged one. */
    public static GmRole parse(String value) {
        if (value == null) return PLAYER;
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return PLAYER;
        }
    }
}
