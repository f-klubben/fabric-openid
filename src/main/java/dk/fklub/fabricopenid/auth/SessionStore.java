package dk.fklub.fabricopenid.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class SessionStore {
    private static final Logger LOG = LoggerFactory.getLogger("fabric-openid");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = Path.of("config", "fabric-openid-sessions.json");

    private static final class Stored {
        Map<String, LoginSession> sessions;
    }

    private final Path path;
    private final Map<String, LoginSession> sessions = new HashMap<>();

    SessionStore() {
        this(PATH);
    }

    SessionStore(Path path) {
        this.path = path;
        load();
    }

    synchronized LoginSession get(UUID player) {
        return sessions.get(player.toString());
    }

    synchronized void put(UUID player, LoginSession session) {
        sessions.put(player.toString(), session);
        save();
    }

    private void load() {
        if (!Files.exists(path)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(path)) {
            Stored stored = GSON.fromJson(reader, Stored.class);
            if (stored != null && stored.sessions != null) {
                sessions.putAll(stored.sessions);
            }
        } catch (IOException | JsonParseException e) {
            LOG.warn("fabric-openid: cannot read {}; everyone has to log in again", path, e);
        }
    }

    private void save() {
        Stored stored = new Stored();
        stored.sessions = sessions;
        try {
            Files.createDirectories(path.getParent());
            Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temporary, GSON.toJson(stored));
            try {
                Files.setPosixFilePermissions(temporary, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
            }
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.warn("fabric-openid: cannot write {}; sessions will be lost on restart", path, e);
        }
    }
}
