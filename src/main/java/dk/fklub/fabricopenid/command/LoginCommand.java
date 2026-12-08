package dk.fklub.fabricopenid.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dk.fklub.fabricopenid.auth.LoginService;
import java.net.URI;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class LoginCommand {
    private LoginCommand() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> create(LoginService service) {
        return Commands.literal("login").executes(context -> {
            ServerPlayer player = context.getSource().getPlayer();
            if (player == null) {
                context.getSource().sendFailure(Component.literal("Only players can use /login."));
                return 0;
            }
            Optional<String> url = service.beginLogin(player.getUUID());
            if (url.isEmpty()) {
                player.sendSystemMessage(Component.literal("Login is not configured on this server."));
                return 0;
            }
            player.sendSystemMessage(Component.literal("Log in with your F-Klub account: ").append(link(url.get())));
            return 1;
        });
    }

    private static Component link(String url) {
        return Component.literal(url)
                .withStyle(style -> style.withClickEvent(new ClickEvent.OpenUrl(URI.create(url))));
    }
}
