package emu.grasscutter.server.http.gm;

import static com.mongodb.client.model.Filters.eq;
import static com.mongodb.client.model.Filters.exists;

import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import emu.grasscutter.database.DatabaseManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.bson.Document;

/**
 * Web accounts, stored as plain BSON documents in {@code gm_users}.
 *
 * <p>The collection is accessed through the raw Mongo driver rather than through a Morphia entity:
 * the mapping layer needs a no-argument constructor and lifecycle hooks to line up with whatever is
 * on disk, and an account row is simple enough that a hand-written mapping is both shorter and
 * impossible to break with a schema change.
 *
 * <p>{@code _id} is the lowercase username, so "Player" and "player" cannot both register and a
 * duplicate registration is a single insert that fails.
 */
public final class GmUserStore {
    private static final String COLLECTION = "gm_users";
    private static volatile boolean indexesReady;

    private GmUserStore() {}

    private static MongoCollection<Document> users() {
        var collection = DatabaseManager.getGameDatabase().getCollection(COLLECTION);
        if (!indexesReady) {
            synchronized (GmUserStore.class) {
                if (!indexesReady) {
                    // One game UID may back at most one web account.
                    collection.createIndex(
                            Indexes.ascending("uid"),
                            new IndexOptions()
                                    .unique(true)
                                    .partialFilterExpression(exists("uid")));
                    indexesReady = true;
                }
            }
        }
        return collection;
    }

    public static String key(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    public static Optional<GmUser> find(String username) {
        var key = key(username);
        if (key.isEmpty()) return Optional.empty();
        return Optional.ofNullable(users().find(eq("_id", key)).first()).map(GmUserStore::from);
    }

    public static Optional<GmUser> findByUid(int uid) {
        return Optional.ofNullable(users().find(eq("uid", uid)).first()).map(GmUserStore::from);
    }

    public static boolean uidTaken(int uid) {
        return users().find(eq("uid", uid)).first() != null;
    }

    /** False when the username is already registered. */
    public static boolean create(GmUser user) {
        try {
            users().insertOne(toDocument(user));
            return true;
        } catch (MongoWriteException duplicate) {
            return false;
        }
    }

    public static void save(GmUser user) {
        users().replaceOne(eq("_id", key(user.username)), toDocument(user));
    }

    public static List<GmUser> all() {
        var result = new ArrayList<GmUser>();
        for (var document : users().find().sort(new Document("createdAt", 1))) {
            result.add(from(document));
        }
        return result;
    }

    public static long count() {
        return users().estimatedDocumentCount();
    }

    private static Document toDocument(GmUser user) {
        return new Document("_id", key(user.username))
                .append("username", user.username)
                .append("passwordHash", user.passwordHash)
                .append("role", user.role)
                .append("permissions", user.permissions == null ? List.of() : user.permissions)
                .append("uid", user.uid)
                .append("enabled", user.enabled)
                .append("createdAt", user.createdAt)
                .append("createdBy", user.createdBy)
                .append("lastLoginAt", user.lastLoginAt);
    }

    private static GmUser from(Document document) {
        var user = new GmUser();
        user.username = document.getString("username");
        if (user.username == null) user.username = document.getString("_id");
        user.passwordHash = document.getString("passwordHash");
        user.role = document.getString("role");
        user.permissions = new ArrayList<>();
        var permissions = document.getList("permissions", String.class);
        if (permissions != null) user.permissions.addAll(permissions);
        var uid = document.get("uid");
        user.uid = uid instanceof Number number ? number.intValue() : null;
        user.enabled = !Boolean.FALSE.equals(document.getBoolean("enabled"));
        user.createdAt = asLong(document, "createdAt");
        user.createdBy = document.getString("createdBy");
        user.lastLoginAt = asLong(document, "lastLoginAt");
        return user;
    }

    /**
     * BSON distinguishes int32 from int64; a document written by hand (or by an older tool) may
     * carry either, and {@code getLong} throws on the narrower type.
     */
    private static long asLong(Document document, String field) {
        var value = document.get(field);
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
