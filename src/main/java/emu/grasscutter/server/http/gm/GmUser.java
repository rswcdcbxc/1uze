package emu.grasscutter.server.http.gm;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * A web account. Stored in the {@code gm_users} collection with {@code _id} set to the lowercase
 * username, which is what makes registration a single atomic insert.
 */
public final class GmUser {
    public String username;
    public String passwordHash;
    public String role = GmRole.PLAYER.name();
    /** Extra grants on top of the role defaults. */
    public List<String> permissions = new ArrayList<>();
    /** The bound game UID. Written once at registration and never updated after that. */
    public Integer uid;
    public boolean enabled = true;
    public long createdAt;
    public String createdBy = "register";
    public long lastLoginAt;

    public GmRole role() {
        return GmRole.parse(role);
    }

    public Set<GmPermission> effectivePermissions() {
        var result = EnumSet.noneOf(GmPermission.class);
        result.addAll(role().defaults());
        for (var key : permissions) {
            var permission = GmPermission.byKey(key);
            if (permission != null) result.add(permission);
        }
        return result;
    }

    public boolean has(GmPermission permission) {
        return effectivePermissions().contains(permission);
    }

    public List<String> permissionKeys() {
        return effectivePermissions().stream().map(GmPermission::key).sorted().toList();
    }
}
