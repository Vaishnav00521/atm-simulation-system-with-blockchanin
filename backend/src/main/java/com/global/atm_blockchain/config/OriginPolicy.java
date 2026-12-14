package com.global.atm_blockchain.config;

import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.AuthProperties;
import com.global.atm_blockchain.config.properties.WebAuthnProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;

/**
 * Where secrets are required, the frontends trusted to call the API must be named exactly and
 * be reached over HTTPS. A mistake here stops the start instead of opening the API.
 * The one exception is this machine itself, for running the whole stack locally.
 */
@Component
public class OriginPolicy {

    private static final Set<String> THIS_MACHINE = Set.of("localhost", "127.0.0.1", "[::1]");

    public OriginPolicy(AppProperties app, WebAuthnProperties webauthn, AuthProperties auth) {
        if (!app.security().requireSecrets()) {
            return;
        }
        require("CORS_ALLOWED_ORIGINS", app.cors().allowedOrigins());
        require("WEBAUTHN_ORIGINS", webauthn.origins());
        if (!auth.cookie().secure() && !app.cors().allowedOrigins().stream().allMatch(OriginPolicy::isThisMachine)) {
            throw new IllegalStateException("The sign-in cookie must be Secure (APP_AUTH_COOKIE_SECURE) "
                    + "unless every allowed origin is this machine");
        }
    }

    private static void require(String setting, List<String> origins) {
        for (String origin : origins) {
            if (!isExact(origin)) {
                throw new IllegalStateException(setting + " must list exact https origins, such as "
                        + "https://app.example.com, with no wildcard or path. Refused: " + origin);
            }
        }
    }

    static boolean isExact(String origin) {
        try {
            URI uri = new URI(origin);
            boolean secure = "https".equals(uri.getScheme())
                    || ("http".equals(uri.getScheme()) && isThisMachine(origin));
            return secure && !origin.contains("*") && uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getRawPath().isEmpty() && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (URISyntaxException notAnAddress) {
            return false;
        }
    }

    private static boolean isThisMachine(String origin) {
        try {
            String host = new URI(origin).getHost();
            return host != null && THIS_MACHINE.contains(host);
        } catch (URISyntaxException notAnAddress) {
            return false;
        }
    }
}
