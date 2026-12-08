package dk.fklub.fabricopenid.auth;

import com.nimbusds.oauth2.sdk.id.State;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.openid.connect.sdk.Nonce;
import com.nimbusds.openid.connect.sdk.claims.IDTokenClaimsSet;
import dk.fklub.fabricopenid.config.Config;
import dk.fklub.fabricopenid.players.Players;
import dk.fklub.fabricopenid.web.CallbackServer;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LoginService implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger("fabric-openid");

    private final Config config;
    private ProviderClient provider;
    private final LoginManager logins = new LoginManager();

    private Players players;
    private CallbackServer callback;

    public LoginService(Config config) {
        this.config = config;
    }

    public void start(Players players) {
        this.players = players;
        if (!config.enabled()) {
            LOG.warn("fabric-openid: config/fabric-openid.json is incomplete; /login is disabled");
            return;
        }
        try {
            provider = new ProviderClient(config);
            callback = new CallbackServer(config.listenHost(), config.listenPort(), this::callback);
            callback.start();
            LOG.info("fabric-openid: login callback listening on {}:{}/callback", config.listenHost(), callback.port());
        } catch (IllegalArgumentException e) {
            callback = null;
            LOG.error("fabric-openid: config/fabric-openid.json is invalid; /login is disabled", e);
        } catch (IOException e) {
            callback = null;
            LOG.error("fabric-openid: cannot bind {}:{}; /login is disabled", config.listenHost(), config.listenPort(), e);
        }
    }

    public Optional<String> beginLogin(UUID player) {
        if (callback == null) {
            return Optional.empty();
        }
        CodeVerifier verifier = new CodeVerifier();
        Nonce nonce = new Nonce();
        State state = logins.create(player, verifier, nonce);
        return Optional.of(provider.authorizeUrl(state, verifier, nonce));
    }

    private CallbackServer.Outcome callback(Map<String, String> query) {
        String state = query.get("state");
        if (state == null || state.isBlank()) {
            return new CallbackServer.Outcome(400, "Login failed", "The login link has no state.");
        }
        Optional<PendingLogin> taken = logins.take(state);
        if (taken.isEmpty()) {
            return new CallbackServer.Outcome(400, "Login failed", "This login link has expired or has already been used.");
        }
        PendingLogin login = taken.get();

        if (query.containsKey("error")) {
            players.notify(login.player(), "Login cancelled.");
            return new CallbackServer.Outcome(403, "Login cancelled", "Return to Minecraft and run /login again.");
        }

        String code = query.get("code");
        if (code == null || code.isBlank()) {
            players.notify(login.player(), "Login failed: the provider returned no code.");
            return new CallbackServer.Outcome(400, "Login failed", "The provider returned no authorization code.");
        }

        try {
            IDTokenClaimsSet claims = provider.exchange(code, login.verifier(), login.nonce());
            List<String> groups = claims.getStringListClaim("groups");
            players.syncTags(login.player(), groups == null ? List.of() : groups, config.tagPrefix());
            players.notify(login.player(), "Logged in as " + username(claims) + ".");
            return new CallbackServer.Outcome(200, "Logged in", "Return to Minecraft.");
        } catch (LoginException e) {
            LOG.warn("fabric-openid: login failed", e);
            players.notify(login.player(), "Login failed: " + e.getMessage());
            return new CallbackServer.Outcome(502, "Login failed", "The provider rejected the login. Check the server log.");
        }
    }

    private static String username(IDTokenClaimsSet claims) {
        String username = claims.getStringClaim("username");
        return username == null ? "your F-Klub account" : username;
    }

    @Override
    public void close() {
        if (callback != null) {
            callback.close();
            callback = null;
        }
    }
}
