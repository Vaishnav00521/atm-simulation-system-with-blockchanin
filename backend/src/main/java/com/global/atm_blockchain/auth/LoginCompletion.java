package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.common.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** What every successful way of signing in ends with: a session, its cookie and its token. */
@Component
public class LoginCompletion {

    private final SessionService sessions;
    private final RefreshCookies cookies;
    private final ClientIpResolver clientIpResolver;
    private final AntiPhishingPhrases phrases;
    private final KnownDevices devices;

    public LoginCompletion(SessionService sessions, RefreshCookies cookies, ClientIpResolver clientIpResolver,
                           AntiPhishingPhrases phrases, KnownDevices devices) {
        this.devices = devices;
        this.sessions = sessions;
        this.cookies = cookies;
        this.clientIpResolver = clientIpResolver;
        this.phrases = phrases;
    }

    public Map<String, Object> signIn(User user, HttpServletRequest request, HttpServletResponse response) {
        SessionService.Issued issued = sessions.open(user, clientIpResolver.resolve(request),
                request.getHeader(HttpHeaders.USER_AGENT));
        cookies.write(response, issued.refreshToken(), issued.cookieExpires());
        devices.signedIn(user, request, response, clientIpResolver.resolve(request));
        return body(issued.accessToken(), user);
    }

    public Map<String, Object> body(String accessToken, User user) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("token", accessToken);
        body.put("username", user.getUsername());
        body.put("status", "success");
        body.put("antiPhishingPhrase", phrases.of(user));
        body.put("totpEnabled", Boolean.TRUE.equals(user.getTotpEnabled()));
        body.put("role", user.getRole());
        return body;
    }
}
