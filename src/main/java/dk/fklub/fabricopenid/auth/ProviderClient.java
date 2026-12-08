package dk.fklub.fabricopenid.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.oauth2.sdk.AuthorizationCode;
import com.nimbusds.oauth2.sdk.AuthorizationCodeGrant;
import com.nimbusds.oauth2.sdk.AuthorizationGrant;
import com.nimbusds.oauth2.sdk.ParseException;
import com.nimbusds.oauth2.sdk.RefreshTokenGrant;
import com.nimbusds.oauth2.sdk.ResponseType;
import com.nimbusds.oauth2.sdk.Scope;
import com.nimbusds.oauth2.sdk.TokenErrorResponse;
import com.nimbusds.oauth2.sdk.TokenRequest;
import com.nimbusds.oauth2.sdk.TokenResponse;
import com.nimbusds.oauth2.sdk.auth.ClientSecretPost;
import com.nimbusds.oauth2.sdk.auth.Secret;
import com.nimbusds.oauth2.sdk.http.HTTPRequest;
import com.nimbusds.oauth2.sdk.http.HTTPResponse;
import com.nimbusds.oauth2.sdk.id.ClientID;
import com.nimbusds.oauth2.sdk.id.Issuer;
import com.nimbusds.oauth2.sdk.id.State;
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.oauth2.sdk.token.BearerAccessToken;
import com.nimbusds.oauth2.sdk.token.RefreshToken;
import com.nimbusds.openid.connect.sdk.AuthenticationRequest;
import com.nimbusds.openid.connect.sdk.Nonce;
import com.nimbusds.openid.connect.sdk.OIDCTokenResponse;
import com.nimbusds.openid.connect.sdk.UserInfoRequest;
import com.nimbusds.openid.connect.sdk.UserInfoResponse;
import com.nimbusds.openid.connect.sdk.claims.IDTokenClaimsSet;
import com.nimbusds.openid.connect.sdk.validators.IDTokenValidator;
import dk.fklub.fabricopenid.config.Config;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.util.List;

public final class ProviderClient {
    private static final Scope SCOPE = new Scope("openid", "profile", "groups");
    private static final JWSAlgorithm ALGORITHM = JWSAlgorithm.RS256;

    public record Tokens(String accessToken, String refreshToken) {
    }

    public record Login(IDTokenClaimsSet claims, Tokens tokens) {
    }

    private final Config config;
    private final ClientID clientId;
    private final IDTokenValidator validator;

    public ProviderClient(Config config) {
        this.config = config;
        this.clientId = new ClientID(config.clientId());
        try {
            this.validator = new IDTokenValidator(
                    new Issuer(config.issuer()),
                    clientId,
                    ALGORITHM,
                    URI.create(config.issuer() + "/o/.well-known/jwks.json").toURL(),
                    new DefaultResourceRetriever(5000, 5000));
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public String authorizeUrl(State state, CodeVerifier verifier, Nonce nonce) {
        AuthenticationRequest request = new AuthenticationRequest.Builder(
                new ResponseType(ResponseType.Value.CODE), SCOPE, clientId, URI.create(config.redirectUri()))
                .endpointURI(URI.create(config.issuer() + "/o/authorize/"))
                .state(state)
                .nonce(nonce)
                .codeChallenge(verifier, CodeChallengeMethod.S256)
                .build();
        return request.toURI().toString();
    }

    public Login exchange(String code, CodeVerifier verifier, Nonce nonce) throws LoginException {
        try {
            AuthorizationGrant grant = new AuthorizationCodeGrant(
                    new AuthorizationCode(code), URI.create(config.redirectUri()), verifier);
            HTTPRequest http = tokenRequest(grant).toHTTPRequest();
            http.setConnectTimeout(10000);
            http.setReadTimeout(15000);
            HTTPResponse response = http.send();
            if (!response.indicatesSuccess()) {
                TokenErrorResponse error = TokenErrorResponse.parse(response);
                throw new LoginException("the provider rejected the login: " + error.getErrorObject().getDescription());
            }
            OIDCTokenResponse tokens = OIDCTokenResponse.parse(response);
            IDTokenClaimsSet claims = validator.validate(tokens.getOIDCTokens().getIDToken(), nonce);
            RefreshToken refresh = tokens.getOIDCTokens().getRefreshToken();
            return new Login(claims, new Tokens(tokens.getOIDCTokens().getAccessToken().getValue(),
                    refresh == null ? null : refresh.getValue()));
        } catch (ParseException | IOException | BadJOSEException | JOSEException e) {
            throw new LoginException(e.getMessage());
        }
    }

    public List<String> groups(String accessToken) throws LoginException {
        try {
            HTTPRequest http = new UserInfoRequest(
                    URI.create(config.issuer() + "/o/userinfo/"), new BearerAccessToken(accessToken)).toHTTPRequest();
            http.setConnectTimeout(10000);
            http.setReadTimeout(15000);
            HTTPResponse response = http.send();
            if (!response.indicatesSuccess()) {
                throw new LoginException("the provider rejected the access token");
            }
            List<String> groups = UserInfoResponse.parse(response)
                    .toSuccessResponse().getUserInfo().getStringListClaim("groups");
            return groups == null ? List.of() : groups;
        } catch (ParseException | IOException e) {
            throw new LoginException(e.getMessage());
        }
    }

    public Tokens refresh(String refreshToken) throws LoginException {
        try {
            AuthorizationGrant grant = new RefreshTokenGrant(new RefreshToken(refreshToken));
            HTTPRequest http = tokenRequest(grant).toHTTPRequest();
            http.setConnectTimeout(10000);
            http.setReadTimeout(15000);
            HTTPResponse response = http.send();
            if (!response.indicatesSuccess()) {
                throw new LoginException("the provider rejected the refresh token");
            }
            com.nimbusds.oauth2.sdk.token.Tokens tokens =
                    TokenResponse.parse(response).toSuccessResponse().getTokens();
            RefreshToken refresh = tokens.getRefreshToken();
            return new Tokens(tokens.getAccessToken().getValue(), refresh == null ? null : refresh.getValue());
        } catch (ParseException | IOException e) {
            throw new LoginException(e.getMessage());
        }
    }

    private TokenRequest tokenRequest(AuthorizationGrant grant) {
        URI endpoint = URI.create(config.issuer() + "/o/token/");
        if (config.clientSecret() == null || config.clientSecret().isBlank()) {
            return new TokenRequest(endpoint, clientId, grant, null);
        }
        return new TokenRequest(endpoint, new ClientSecretPost(clientId, new Secret(config.clientSecret())), grant, null);
    }
}
