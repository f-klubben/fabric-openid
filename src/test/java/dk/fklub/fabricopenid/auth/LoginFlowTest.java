package dk.fklub.fabricopenid.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.nimbusds.oauth2.sdk.pkce.CodeChallenge;
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dk.fklub.fabricopenid.TestJwt;
import dk.fklub.fabricopenid.config.Config;
import dk.fklub.fabricopenid.players.Players;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginFlowTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final TestJwt keys = new TestJwt();
    private TestProvider provider;
    private FakePlayers players;
    private LoginService service;
    private int callbackPort;

    @BeforeEach
    void start() throws IOException {
        callbackPort = freePort();
        provider = new TestProvider(keys, "minecraft");
        players = new FakePlayers();
        service = new LoginService(new Config(
                provider.issuer(),
                "minecraft",
                "",
                "http://127.0.0.1:" + callbackPort,
                "127.0.0.1",
                callbackPort,
                "fklub:"));
        service.start(players);
    }

    @AfterEach
    void stop() {
        service.close();
        provider.close();
    }

    @Test
    void successfulLoginSyncsTheGroupsClaimAsTags() throws Exception {
        UUID player = UUID.randomUUID();
        Map<String, String> authorize = begin(player);

        assertEquals("code", authorize.get("response_type"));
        assertEquals("openid profile groups", authorize.get("scope"));
        assertEquals("S256", authorize.get("code_challenge_method"));
        assertEquals("http://127.0.0.1:" + callbackPort + "/callback", authorize.get("redirect_uri"));

        provider.expect(authorize.get("code_challenge"), authorize.get("redirect_uri"), authorize.get("nonce"));
        assertEquals(200, callback(authorize.get("state")));

        TagCall call = players.tagCalls.poll(2, TimeUnit.SECONDS);
        assertNotNull(call);
        assertEquals(List.of("TREO", "F-Kult"), call.groups());
        assertEquals("fklub:", call.prefix());

        String notification = players.notifications.poll(2, TimeUnit.SECONDS);
        assertNotNull(notification);
        assertTrue(notification.contains("kresten"));
    }

    @Test
    void loginLinksAreSingleUse() throws Exception {
        Map<String, String> authorize = begin(UUID.randomUUID());
        provider.expect(authorize.get("code_challenge"), authorize.get("redirect_uri"), authorize.get("nonce"));

        assertEquals(200, callback(authorize.get("state")));
        assertNotNull(players.tagCalls.poll(2, TimeUnit.SECONDS));
        assertEquals(400, callback(authorize.get("state")));
        assertTrue(players.tagCalls.isEmpty());
    }

    @Test
    void aForgedIdTokenIsRejected() throws Exception {
        Map<String, String> authorize = begin(UUID.randomUUID());
        provider.expect(authorize.get("code_challenge"), authorize.get("redirect_uri"), authorize.get("nonce"));
        provider.corruptSignature = true;

        assertEquals(502, callback(authorize.get("state")));
        assertTrue(players.tagCalls.isEmpty());
        String notification = players.notifications.poll(2, TimeUnit.SECONDS);
        assertNotNull(notification);
        assertTrue(notification.startsWith("Login failed"));
    }

    @Test
    void unknownStateIsRejected() throws Exception {
        assertEquals(400, callback("not-a-real-state"));
        assertTrue(players.notifications.isEmpty());
    }

    @Test
    void groupsAreResyncedWhileThePlayerStaysLoggedIn() throws Exception {
        UUID player = UUID.randomUUID();
        login(player);
        assertNotNull(players.tagCalls.poll(2, TimeUnit.SECONDS));

        provider.groups = List.of("TREO");
        service.joined(player);

        TagCall call = players.tagCalls.poll(2, TimeUnit.SECONDS);
        assertNotNull(call);
        assertEquals(List.of("TREO"), call.groups());
    }

    @Test
    void anExpiredAccessTokenIsRefreshedBeforeTheNextSync() throws Exception {
        UUID player = UUID.randomUUID();
        login(player);
        assertNotNull(players.tagCalls.poll(2, TimeUnit.SECONDS));

        provider.accessExpired = true;
        service.joined(player);

        TagCall call = players.tagCalls.poll(2, TimeUnit.SECONDS);
        assertNotNull(call);
        assertEquals(List.of("TREO", "F-Kult"), call.groups());
    }

    private void login(UUID player) throws Exception {
        Map<String, String> authorize = begin(player);
        provider.expect(authorize.get("code_challenge"), authorize.get("redirect_uri"), authorize.get("nonce"));
        assertEquals(200, callback(authorize.get("state")));
    }

    private Map<String, String> begin(UUID player) {
        String url = service.beginLogin(player).orElseThrow();
        assertTrue(url.startsWith(provider.issuer() + "/o/authorize/"));
        return params(URI.create(url).getRawQuery());
    }

    private int callback(String state) throws IOException, InterruptedException {
        String url = "http://127.0.0.1:" + callbackPort + "/callback?code=the-code&state=" + state;
        HttpResponse<String> response = HTTP.send(
                HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        return response.statusCode();
    }

    private static Map<String, String> params(String raw) {
        Map<String, String> values = new HashMap<>();
        for (String pair : raw.split("&")) {
            int separator = pair.indexOf('=');
            values.put(
                    URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8));
        }
        return values;
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    record TagCall(List<String> groups, String prefix) {
    }

    static final class FakePlayers implements Players {
        final BlockingQueue<String> notifications = new LinkedBlockingQueue<>();
        final BlockingQueue<TagCall> tagCalls = new LinkedBlockingQueue<>();

        @Override
        public void notify(UUID player, String message) {
            notifications.add(message);
        }

        @Override
        public void syncTags(UUID player, Collection<String> groups, String prefix) {
            tagCalls.add(new TagCall(List.copyOf(groups), prefix));
        }
    }

    static final class TestProvider implements AutoCloseable {
        private final HttpServer server;
        private final TestJwt keys;
        private final String clientId;
        private final Gson gson = new Gson();

        volatile String challenge;
        volatile String redirectUri;
        volatile String nonce;
        volatile boolean corruptSignature;
        volatile boolean accessExpired;
        volatile List<String> groups = List.of("TREO", "F-Kult");

        TestProvider(TestJwt keys, String clientId) throws IOException {
            this.keys = keys;
            this.clientId = clientId;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/o/.well-known/jwks.json", exchange ->
                    respond(exchange, 200, keys.jwks()));
            server.createContext("/o/userinfo/", exchange -> {
                String authorization = exchange.getRequestHeaders().getFirst("Authorization");
                boolean accepted = "Bearer access-refreshed".equals(authorization)
                        || ("Bearer access".equals(authorization) && !accessExpired);
                if (!accepted) {
                    respond(exchange, 401, "{\"error\":\"invalid_token\"}");
                    return;
                }
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("sub", "member-1");
                body.put("username", "kresten");
                body.put("groups", groups);
                respond(exchange, 200, gson.toJson(body));
            });
            server.createContext("/o/token/", exchange -> {
                Map<String, String> form = form(exchange);
                if ("refresh_token".equals(form.get("grant_type"))) {
                    if (!"refresh".equals(form.get("refresh_token"))) {
                        respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                        return;
                    }
                    respond(exchange, 200, gson.toJson(refreshed()));
                    return;
                }
                if (!"the-code".equals(form.get("code"))
                        || challenge == null
                        || !challenge.equals(CodeChallenge.compute(CodeChallengeMethod.S256, new CodeVerifier(form.get("code_verifier"))).getValue())
                        || !redirectUri.equals(form.get("redirect_uri"))) {
                    respond(exchange, 400, "{\"error\":\"invalid_grant\"}");
                    return;
                }
                respond(exchange, 200, gson.toJson(tokens()));
            });
            server.start();
        }

        void expect(String challenge, String redirectUri, String nonce) {
            this.challenge = challenge;
            this.redirectUri = redirectUri;
            this.nonce = nonce;
        }

        String issuer() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        private Map<String, Object> tokens() {
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("iss", issuer());
            claims.put("aud", clientId);
            claims.put("sub", "member-1");
            claims.put("username", "kresten");
            claims.put("groups", List.of("TREO", "F-Kult"));
            claims.put("nonce", nonce);
            claims.put("iat", Instant.now().getEpochSecond());
            claims.put("exp", Instant.now().getEpochSecond() + 300);
            String idToken = keys.token(claims);
            if (corruptSignature) {
                String[] parts = idToken.split("\\.");
                parts[2] = (parts[2].charAt(0) == 'A' ? 'B' : 'A') + parts[2].substring(1);
                idToken = String.join(".", parts);
            }
            Map<String, Object> tokens = new LinkedHashMap<>();
            tokens.put("access_token", "access");
            tokens.put("refresh_token", "refresh");
            tokens.put("token_type", "Bearer");
            tokens.put("id_token", idToken);
            return tokens;
        }

        private Map<String, Object> refreshed() {
            Map<String, Object> tokens = new LinkedHashMap<>();
            tokens.put("access_token", "access-refreshed");
            tokens.put("refresh_token", "refresh-refreshed");
            tokens.put("token_type", "Bearer");
            return tokens;
        }

        private static Map<String, String> form(HttpExchange exchange) throws IOException {
            return params(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        }

        private static void respond(HttpExchange exchange, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream stream = exchange.getResponseBody()) {
                stream.write(bytes);
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
