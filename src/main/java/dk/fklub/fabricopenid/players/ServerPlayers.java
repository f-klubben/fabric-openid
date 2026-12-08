package dk.fklub.fabricopenid.players;

import dk.fklub.fabricopenid.tags.TagSync;
import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public final class ServerPlayers implements Players {
    private final MinecraftServer server;

    public ServerPlayers(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public void notify(UUID player, String message) {
        online(player, online -> online.sendSystemMessage(Component.literal(message)));
    }

    @Override
    public void syncTags(UUID player, Collection<String> groups, String prefix) {
        online(player, online -> {
            TagSync.Plan plan = TagSync.plan(online.entityTags(), groups, prefix);
            plan.add().forEach(online::addTag);
            plan.remove().forEach(online::removeTag);
        });
    }

    private void online(UUID player, Consumer<ServerPlayer> action) {
        server.executeIfPossible(() -> {
            ServerPlayer online = server.getPlayerList().getPlayer(player);
            if (online != null) {
                action.accept(online);
            }
        });
    }
}
