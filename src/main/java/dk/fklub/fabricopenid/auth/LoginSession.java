package dk.fklub.fabricopenid.auth;

public record LoginSession(String username, String accessToken, String refreshToken) {
}
