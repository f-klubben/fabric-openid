package dk.fklub.fabricopenid.players;

import java.util.Collection;
import java.util.UUID;

public interface Players {
    void notify(UUID player, String message);

    void syncTags(UUID player, Collection<String> groups, String prefix);
}
