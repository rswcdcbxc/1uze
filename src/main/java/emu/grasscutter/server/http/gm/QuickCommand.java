package emu.grasscutter.server.http.gm;

/** A saved command a player can run with one click. */
public final class QuickCommand {
    public String id;
    public String name;
    public String command;
    public String description;
    public int order;
    public boolean enabled = true;
    public String createdBy;
    public long createdAt;

    /** The shape the page receives. */
    public java.util.Map<String, Object> toView() {
        var view = new java.util.LinkedHashMap<String, Object>();
        view.put("id", id);
        view.put("name", name);
        view.put("command", command);
        view.put("description", description == null ? "" : description);
        view.put("order", order);
        view.put("enabled", enabled);
        view.put("createdBy", createdBy == null ? "" : createdBy);
        view.put("createdAt", createdAt);
        return view;
    }
}
