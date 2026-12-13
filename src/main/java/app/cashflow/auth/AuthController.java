package app.cashflow.auth;

import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String COOKIE = "cf_refresh";

    record CodeRequest(@Size(max = 20) String phone) {}

    record VerifyRequest(@Size(max = 20) String phone, @Size(max = 6) String code) {}

    private final AuthService auth;
    private final AppProperties properties;
    private final Db db;
    private final CodeSender sender;

    public AuthController(AuthService auth, AppProperties properties, Db db, CodeSender sender) {
        this.sender = sender;
        this.auth = auth;
        this.properties = properties;
        this.db = db;
    }

    @PostMapping("/code")
    Map<String, Object> code(@RequestBody CodeRequest body, HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        result.put("sent", true);
        // One at a time, committed before the next starts: a burst of requests would
        // otherwise all pass the limits together. Holds for the single server this runs on.
        AuthService.Issued issued;
        synchronized (this) {
            issued = auth.requestCode(body.phone(), request.getRemoteAddr());
        }
        // Sent after the transaction, so a slow provider does not hold a database connection
        if (sender.configured()) {
            sender.send(issued.phone(), issued.code());
        }
        if (properties.otp().expose()) {
            result.put("devCode", issued.code());
        }
        return result;
    }

    @PostMapping("/verify")
    Map<String, Object> verify(@RequestBody VerifyRequest body, HttpServletResponse response) {
        return signedIn(auth.verify(body.phone(), body.code()), response);
    }

    /** The custom header cannot be sent by another site without permission, which stops CSRF. */
    @PostMapping("/refresh")
    Map<String, Object> refresh(@CookieValue(name = COOKIE, required = false) String token,
                                @RequestHeader(name = "X-Requested-With", required = false) String marker,
                                HttpServletResponse response) {
        if (token == null || marker == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Sign in again");
        }
        return signedIn(auth.refresh(token), response);
    }

    @PostMapping("/logout")
    Map<String, Object> logout(@CookieValue(name = COOKIE, required = false) String token,
                               @RequestHeader(name = "X-Requested-With", required = false) String marker,
                               HttpServletResponse response) {
        if (token != null && marker != null) {
            auth.logout(token);
            writeCookie(response, "", Duration.ZERO);
        }
        return Map.of("signedOut", true);
    }

    private Map<String, Object> signedIn(AuthService.Tokens tokens, HttpServletResponse response) {
        writeCookie(response, tokens.refresh(), AuthService.REFRESH);
        String phone = db.sql("select phone from users where id = ?").params(tokens.userId())
                .query(String.class).single();
        return Map.of("accessToken", tokens.access(), "phone", phone);
    }

    private void writeCookie(HttpServletResponse response, String value, Duration age) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, value)
                .httpOnly(true).secure(properties.cookieSecure()).sameSite("Strict")
                .path("/api/auth").maxAge(age).build().toString());
    }
}
