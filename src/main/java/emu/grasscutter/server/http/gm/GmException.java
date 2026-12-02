package emu.grasscutter.server.http.gm;

/** A request rejection with the HTTP status the route should answer with. */
public class GmException extends RuntimeException {
    private final int status;

    public GmException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
