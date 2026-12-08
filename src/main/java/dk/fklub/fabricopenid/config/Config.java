package dk.fklub.fabricopenid.config;

public record Config(
        String issuer,
        String clientId,
        String clientSecret,
        String publicUrl,
        String listenHost,
        int listenPort,
        String tagPrefix
) {
    public Config {
        issuer = stripTrailingSlash(issuer);
        publicUrl = stripTrailingSlash(publicUrl);
        listenHost = listenHost == null || listenHost.isBlank() ? "127.0.0.1" : listenHost;
        tagPrefix = tagPrefix == null || tagPrefix.isBlank() ? "fklub:" : tagPrefix;
    }

    public boolean enabled() {
        return issuer != null && !issuer.isBlank()
                && clientId != null && !clientId.isBlank()
                && publicUrl != null && !publicUrl.isBlank()
                && listenPort > 0;
    }

    public String redirectUri() {
        return publicUrl + "/callback";
    }

    private static String stripTrailingSlash(String value) {
        if (value == null) {
            return null;
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
