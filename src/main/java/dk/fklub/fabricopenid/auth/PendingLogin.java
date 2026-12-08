package dk.fklub.fabricopenid.auth;

import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.openid.connect.sdk.Nonce;
import java.time.Instant;
import java.util.UUID;

public record PendingLogin(UUID player, CodeVerifier verifier, Nonce nonce, Instant expiresAt) {
}
