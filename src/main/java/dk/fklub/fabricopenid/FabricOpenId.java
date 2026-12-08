package dk.fklub.fabricopenid;

import dk.fklub.fabricopenid.auth.LoginService;
import dk.fklub.fabricopenid.command.LoginCommand;
import dk.fklub.fabricopenid.config.ConfigLoader;
import dk.fklub.fabricopenid.players.ServerPlayers;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

public final class FabricOpenId implements ModInitializer {
    private final LoginService service = new LoginService(ConfigLoader.load());

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(LoginCommand.create(service)));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> service.start(new ServerPlayers(server)));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> service.joined(handler.player.getUUID()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> service.left(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> service.close());
    }
}
