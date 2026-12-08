package dk.fklub.fabricopenid.auth;

import com.nimbusds.oauth2.sdk.id.State;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.openid.connect.sdk.Nonce;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class LoginManager {
    private static final Duration LIFETIME = Duration.ofMinutes(10);

    private final ConcurrentHashMap<String, PendingLogin> pending = new ConcurrentHashMap<>();

    public State create(UUID player, CodeVerifier verifier, Nonce nonce) {
        Instant now = Instant.now();
        pending.values().removeIf(login -> !login.expiresAt().isAfter(now));
        State state = new State();
        pending.put(state.getValue(), new PendingLogin(player, verifier, nonce, now.plus(LIFETIME)));
        return state;
    }

    public Optional<PendingLogin> take(String state) {
        PendingLogin login = pending.remove(state);
        if (login == null || !login.expiresAt().isAfter(Instant.now())) {
            return Optional.empty();
        }
        return Optional.of(login);
    }
}
