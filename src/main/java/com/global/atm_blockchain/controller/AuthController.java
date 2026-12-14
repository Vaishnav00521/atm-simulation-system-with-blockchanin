package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.RegistrationService;
import com.global.atm_blockchain.auth.*;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.config.properties.AppProperties;
import com.global.atm_blockchain.config.properties.LedgerProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.exception.ConfirmationFailed;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import com.global.atm_blockchain.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.security.SecureRandom;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final int MAX_USERNAME_LENGTH = 100;
    private static final int MAX_PHRASE_LENGTH = 100;
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Credentials(String username, String password, String confirmPassword,
                              String totpCode, String recoveryCode) {}

    /** The code is from the authenticator app, or a recovery code; needed only with two-factor on. */
    public record PasswordChange(String password, String newPassword, String code) {}

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordConfirmation passwords;
    private final TwoFactorService twoFactor;
    private final SessionService sessions;
    private final RefreshCookies cookies;
    private final LoginCompletion loginCompletion;
    private final AntiPhishingPhrases phrases;
    private final RateLimits limits;
    private final AuditLogService auditLogService;
    private final ClientIpResolver clientIpResolver;
    private final RegistrationService registrationService;
    private final AdminAccount admin;
    private final BigDecimal openingBalance;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder,
                          PasswordConfirmation passwords, TwoFactorService twoFactor, SessionService sessions,
                          RefreshCookies cookies, LoginCompletion loginCompletion, AntiPhishingPhrases phrases,
                          RateLimits limits, AuditLogService auditLogService, ClientIpResolver clientIpResolver,
                          RegistrationService registrationService, AppProperties properties,
                          LedgerProperties ledger, AdminAccount admin) {
        this.admin = admin;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwords = passwords;
        this.twoFactor = twoFactor;
        this.sessions = sessions;
        this.cookies = cookies;
        this.loginCompletion = loginCompletion;
        this.phrases = phrases;
        this.limits = limits;
        this.auditLogService = auditLogService;
        this.clientIpResolver = clientIpResolver;
        this.registrationService = registrationService;
        this.openingBalance = properties.features().demoBalances() ? ledger.openingBalance() : BigDecimal.ZERO;
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody Credentials body, HttpServletRequest request,
                                        HttpServletResponse response) {
        String clientIp = clientIpResolver.resolve(request);
        String username = body.username();
        PasswordPolicy.requireValidUsername(username);
        PasswordPolicy.requireAcceptable(username, body.password());
        if (!body.password().equals(body.confirmPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Passwords do not match");
        }
        if (userRepository.findByUsername(username).isPresent() || admin.reserves(username)) {
            auditLogService.logFailure(username, "REGISTER", "Duplicate username attempt", clientIp);
            throw new ApiException(HttpStatus.BAD_REQUEST, "Username already exists!");
        }

        User newUser = new User();
        newUser.setUsername(username);
        newUser.setPassword(passwordEncoder.encode(body.password()));
        newUser.setAccountNumber(String.valueOf(1_000_000_000L + RANDOM.nextLong(9_000_000_000L)));
        newUser.setKycVerified(true);
        newUser.setAntiPhishingPhrase(phrases.derived(username));
        try {
            registrationService.register(newUser, openingBalance);
        } catch (DataIntegrityViolationException e) {
            // Someone else took the name between the check above and the insert
            throw new ApiException(HttpStatus.BAD_REQUEST, "Username already exists!");
        }

        auditLogService.logSuccess(username, "REGISTER", "Account created", clientIp);
        return loginCompletion.signIn(newUser, request, response);
    }

    /** Asked before the password is typed: a genuine site can show the user's phrase. */
    @PostMapping("/precheck")
    public Map<String, String> precheck(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        if (username == null || username.isBlank() || username.length() > MAX_USERNAME_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Username is required");
        }
        return Map.of("antiPhishingPhrase",
                userRepository.findByUsername(username).map(phrases::of).orElseGet(() -> phrases.derived(username)));
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Credentials body, HttpServletRequest request,
                                                     HttpServletResponse response) {
        String clientIp = clientIpResolver.resolve(request);
        String username = body.username();
        if (username == null || username.length() > MAX_USERNAME_LENGTH || body.password() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Username and password are required");
        }
        limits.beginLogin(username);

        User user = userRepository.findByUsername(username).orElse(null);
        if (!passwords.matches(user, body.password())) {
            // Under the account's own spelling, so that it shows in that person's activity
            auditLogService.logFailure(user == null ? username : user.getUsername(), "LOGIN_FAILED",
                    "Invalid credentials", clientIp);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid Credentials");
        }

        boolean secondFactor = Boolean.TRUE.equals(user.getTotpEnabled());
        boolean recovered = false;
        if (secondFactor) {
            if (isBlank(body.totpCode()) && isBlank(body.recoveryCode())) {
                limits.loginSucceeded(username); // nothing wrong was submitted
                // 202 Accepted tells the frontend that a code is needed
                return ResponseEntity.status(HttpStatus.ACCEPTED)
                        .body(Map.of("requiresTotp", true, "message", "Authenticator code required"));
            }
            recovered = !isBlank(body.recoveryCode());
            boolean accepted = recovered
                    ? twoFactor.acceptRecoveryCode(user, body.recoveryCode())
                    : twoFactor.acceptCode(user, body.totpCode());
            if (!accepted) {
                auditLogService.logFailure(user.getUsername(), "LOGIN_FAILED", "Invalid second factor", clientIp);
                throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid or already used code");
            }
        }

        limits.loginSucceeded(username);
        String method = secondFactor
                ? (recovered ? "Password and recovery code" : "Password and authenticator code")
                : "Password";
        auditLogService.logSuccess(user.getUsername(), "LOGIN", method, clientIp);
        return ResponseEntity.ok(loginCompletion.signIn(user, request, response));
    }

    /** A new access token from the refresh cookie, which is replaced at the same time. */
    @PostMapping("/refresh")
    public Map<String, Object> refresh(HttpServletRequest request, HttpServletResponse response) {
        String token = cookies.read(request)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, SessionService.ENDED));
        cookies.requireCsrfToken(request, token);
        SessionService.Issued issued = sessions.refresh(token, clientIpResolver.resolve(request));
        if (issued.refreshToken() != null) {
            cookies.write(response, issued.refreshToken(), issued.cookieExpires());
        }
        return loginCompletion.body(issued.accessToken(), issued.user());
    }

    /** Sent while the person is using the app. A session that hears nothing of them ends. */
    @PostMapping("/keep-alive")
    public Map<String, Boolean> keepAlive(Authentication authentication) {
        if (authentication.getDetails() instanceof JwtUtil.AccessClaims claims) {
            sessions.keepAlive(claims.sessionId());
        }
        return Map.of("active", true);
    }

    /** Ends this session. Works with the cookie alone, so an expired access token does not matter. */
    @PostMapping("/logout")
    public Map<String, String> logout(Authentication authentication, HttpServletRequest request,
                                      HttpServletResponse response) {
        String clientIp = clientIpResolver.resolve(request);
        Optional<String> cookie = cookies.read(request);
        cookie.ifPresent(token -> cookies.requireCsrfToken(request, token));
        cookie.flatMap(sessions::revokeByRefreshToken)
                .ifPresent(username -> auditLogService.logSuccess(username, "LOGOUT", "Session ended", clientIp));
        if (authentication != null && authentication.getDetails() instanceof JwtUtil.AccessClaims claims) {
            sessions.revoke(claims.sessionId());
        }
        cookies.clear(response);
        return Map.of("message", "Logged out");
    }

    @PostMapping("/logout-all")
    public Map<String, Object> logoutEverywhere(Principal principal, HttpServletRequest request,
                                                HttpServletResponse response) {
        User user = currentUser(principal);
        int ended = sessions.revokeAll(user.getId());
        cookies.clear(response);
        auditLogService.logSuccess(user.getUsername(), "LOGOUT_ALL", "Ended " + ended + " sessions",
                clientIpResolver.resolve(request));
        return Map.of("message", "Signed out everywhere", "sessions", ended);
    }

    /** Unlocks the screen: the password, or an authenticator code if two-factor is on. */
    @PostMapping("/step-up")
    public Map<String, Boolean> stepUp(Principal principal, @RequestBody Credentials body) {
        User user = currentUser(principal);
        if (!isBlank(body.password())) {
            passwords.require(user, body.password());
        } else {
            limits.beginConfirmation(user.getUsername());
            if (!Boolean.TRUE.equals(user.getTotpEnabled()) || !twoFactor.acceptCode(user, body.totpCode())) {
                throw new ConfirmationFailed("Invalid or already used code");
            }
            limits.confirmationSucceeded(user.getUsername());
        }
        return Map.of("confirmed", true);
    }

    /** Set or update the user's anti-phishing phrase. Body: { "phrase": "MySecretWord" } */
    @PutMapping("/anti-phishing")
    public Map<String, String> setAntiPhishingPhrase(Principal principal, @RequestBody Map<String, String> body) {
        String phrase = body.get("phrase");
        if (phrase == null || phrase.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Phrase cannot be empty");
        }
        if (phrase.trim().length() > MAX_PHRASE_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Phrase must be at most 100 characters");
        }
        User user = currentUser(principal);
        // Whoever can change the phrase can imitate the sign-in screen, so an open session is not enough
        passwords.require(user, body.get("password"));
        user.setAntiPhishingPhrase(phrase.trim());
        userRepository.save(user);
        auditLogService.logSuccess(user.getUsername(), "ANTI_PHISHING_SET", "Phrase updated", "system");
        return Map.of("message", "Anti-phishing phrase updated successfully");
    }

    /** Ends every session, this one too: whoever knew the old password has to start again. */
    @PostMapping("/password")
    public Map<String, String> changePassword(Principal principal, @RequestBody PasswordChange body,
                                              HttpServletRequest request, HttpServletResponse response) {
        User user = currentUser(principal);
        passwords.require(user, body.password());
        PasswordPolicy.requireAcceptable(user.getUsername(), body.newPassword());
        if (Boolean.TRUE.equals(user.getTotpEnabled())) {
            twoFactor.requireCodeOrRecoveryCode(user, body.code());
        }
        // Only this column: saving the whole user would undo the record that the code was used
        userRepository.changePassword(user.getId(), passwordEncoder.encode(body.newPassword()));
        sessions.revokeAll(user.getId());
        cookies.clear(response);
        auditLogService.logSuccess(user.getUsername(), "PASSWORD_CHANGED", "Password changed",
                clientIpResolver.resolve(request));
        return Map.of("message", "Password changed. Sign in again.");
    }

    private User currentUser(Principal principal) {
        return userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
