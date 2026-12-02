package emu.grasscutter.server.http.gm;

import static com.mongodb.client.model.Filters.eq;

import com.mongodb.client.MongoCollection;
import emu.grasscutter.database.DatabaseManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bson.Document;

/**
 * The quick-command catalogue, stored as plain BSON in {@code gm_quick_commands}.
 *
 * <p>Only staff can write here; players read the enabled entries and run them against their own
 * bound UID.
 */
public final class QuickCommandStore {
    private static final String COLLECTION = "gm_quick_commands";

    private QuickCommandStore() {}

    private static MongoCollection<Document> commands() {
        return DatabaseManager.getGameDatabase().getCollection(COLLECTION);
    }

    public static List<QuickCommand> all(boolean enabledOnly) {
        var query = enabledOnly ? new Document("enabled", true) : new Document();
        var result = new ArrayList<QuickCommand>();
        for (var document : commands().find(query).sort(new Document("order", 1).append("createdAt", 1))) {
            result.add(from(document));
        }
        return result;
    }

    public static Optional<QuickCommand> find(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        return Optional.ofNullable(commands().find(eq("_id", id)).first()).map(QuickCommandStore::from);
    }

    public static QuickCommand create(QuickCommand command) {
        command.id = UUID.randomUUID().toString().replace("-", "");
        command.createdAt = System.currentTimeMillis();
        commands().insertOne(toDocument(command));
        return command;
    }

    public static void save(QuickCommand command) {
        commands().replaceOne(eq("_id", command.id), toDocument(command));
    }

    public static void delete(String id) {
        commands().deleteOne(eq("_id", id));
    }

    private static Document toDocument(QuickCommand command) {
        return new Document("_id", command.id)
                .append("name", command.name)
                .append("command", command.command)
                .append("description", command.description == null ? "" : command.description)
                .append("order", command.order)
                .append("enabled", command.enabled)
                .append("createdBy", command.createdBy == null ? "" : command.createdBy)
                .append("createdAt", command.createdAt);
    }

    private static QuickCommand from(Document document) {
        var command = new QuickCommand();
        command.id = document.getString("_id");
        command.name = document.getString("name");
        command.command = document.getString("command");
        command.description = document.getString("description");
        var order = document.get("order");
        command.order = order instanceof Number number ? number.intValue() : 0;
        command.enabled = !Boolean.FALSE.equals(document.getBoolean("enabled"));
        command.createdBy = document.getString("createdBy");
        var createdAt = document.get("createdAt");
        command.createdAt = createdAt instanceof Number stamp ? stamp.longValue() : 0L;
        return command;
    }
}
