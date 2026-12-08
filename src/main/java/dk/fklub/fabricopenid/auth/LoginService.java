package dk.fklub.fabricopenid.auth;

import com.nimbusds.oauth2.sdk.id.State;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.openid.connect.sdk.Nonce;
import com.nimbusds.openid.connect.sdk.claims.IDTokenClaimsSet;
import dk.fklub.fabricopenid.config.Config;
import dk.fklub.fabricopenid.players.Players;
import dk.fklub.fabricopenid.web.CallbackServer;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class LoginService implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger("fabric-openid");
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(60);

    private final Config config;
    private ProviderClient provider;
    private SessionStore sessions;
    private ScheduledExecutorService poller;
    private final LoginManager logins = new LoginManager();
    private final Set<UUID> online = ConcurrentHashMap.newKeySet();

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
            sessions = new SessionStore();
            callback = new CallbackServer(config.listenHost(), config.listenPort(), this::callback);
            callback.start();
            LOG.info("fabric-openid: login callback listening on {}:{}/callback", config.listenHost(), callback.port());
        } catch (IllegalArgumentException e) {
            callback = null;
            LOG.error("fabric-openid: config/fabric-openid.json is invalid; /login is disabled", e);
            return;
        } catch (IOException e) {
            callback = null;
            LOG.error("fabric-openid: cannot bind {}:{}; /login is disabled", config.listenHost(), config.listenPort(), e);
            return;
        }
        poller = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "fabric-openid-groups");
            thread.setDaemon(true);
            return thread;
        });
        poller.scheduleWithFixedDelay(
                this::pollGroups, POLL_INTERVAL.toSeconds(), POLL_INTERVAL.toSeconds(), TimeUnit.SECONDS);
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

    public void joined(UUID player) {
        online.add(player);
        if (poller != null && sessions != null && sessions.get(player) != null) {
            poller.execute(() -> syncTags(player));
        }
    }

    public void left(UUID player) {
        online.remove(player);
    }

    private void pollGroups() {
        for (UUID player : online) {
            syncTags(player);
        }
    }

    void syncTags(UUID player) {
        LoginSession session = sessions.get(player);
        if (session == null) {
            return;
        }
        try {
            List<String> groups;
            try {
                groups = provider.groups(session.accessToken());
            } catch (LoginException expired) {
                if (session.refreshToken() == null) {
                    throw expired;
                }
                ProviderClient.Tokens tokens = provider.refresh(session.refreshToken());
                session = new LoginSession(
                        session.username(),
                        tokens.accessToken(),
                        tokens.refreshToken() == null ? session.refreshToken() : tokens.refreshToken());
                sessions.put(player, session);
                groups = provider.groups(session.accessToken());
            }
            players.syncTags(player, groups, config.tagPrefix());
        } catch (LoginException e) {
            LOG.warn("fabric-openid: cannot read groups for {}: {}", session.username(), e.getMessage());
        }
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
            ProviderClient.Login result = provider.exchange(code, login.verifier(), login.nonce());
            IDTokenClaimsSet claims = result.claims();
            List<String> groups = claims.getStringListClaim("groups");
            players.syncTags(login.player(), groups == null ? List.of() : groups, config.tagPrefix());
            sessions.put(login.player(), new LoginSession(
                    username(claims), result.tokens().accessToken(), result.tokens().refreshToken()));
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
        if (poller != null) {
            poller.shutdownNow();
            poller = null;
        }
        if (callback != null) {
            callback.close();
            callback = null;
        }
    }
}
