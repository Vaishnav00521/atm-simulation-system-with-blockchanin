package com.global.atm_blockchain.controller;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.global.atm_blockchain.auth.LoginCompletion;
import com.global.atm_blockchain.auth.Passkey;
import com.global.atm_blockchain.auth.PasskeyService;
import com.global.atm_blockchain.auth.PasswordConfirmation;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/auth/webauthn")
public class WebAuthnController {

    public record PasskeyView(Long id, String label, LocalDateTime createdAt, LocalDateTime lastUsedAt) {
        static PasskeyView of(Passkey passkey) {
            return new PasskeyView(passkey.getId(), passkey.getLabel(), passkey.getCreatedAt(), passkey.getLastUsedAt());
        }
    }

    public record Answer(String username, String password, String ceremonyId, String responseJson, String label) {}

    private final PasskeyService passkeys;
    private final PasswordConfirmation passwords;
    private final LoginCompletion loginCompletion;
    private final UserRepository users;
    private final AuditLogService auditLogService;
    private final ClientIpResolver clientIpResolver;

    public WebAuthnController(PasskeyService passkeys, PasswordConfirmation passwords, LoginCompletion loginCompletion,
                              UserRepository users, AuditLogService auditLogService,
                              ClientIpResolver clientIpResolver) {
        this.passkeys = passkeys;
        this.passwords = passwords;
        this.loginCompletion = loginCompletion;
        this.users = users;
        this.auditLogService = auditLogService;
        this.clientIpResolver = clientIpResolver;
    }

    // Registration needs a login and the password, and always applies to the logged-in user

    @PostMapping("/register/start")
    public ObjectNode startRegistration(Principal principal, @RequestBody Answer body) {
        User user = currentUser(principal);
        passwords.require(user, body.password());
        return passkeys.startRegistration(user);
    }

    @PostMapping("/register/finish")
    public PasskeyView finishRegistration(Principal principal, @RequestBody Answer body, HttpServletRequest request) {
        User user = currentUser(principal);
        Passkey passkey = passkeys.finishRegistration(user, body.ceremonyId(), body.responseJson(), body.label());
        auditLogService.logSuccess(user.getUsername(), "WEBAUTHN_REGISTER", "Registered a passkey",
                clientIpResolver.resolve(request));
        return PasskeyView.of(passkey);
    }

    @PostMapping("/authenticate/start")
    public ObjectNode startAuthentication(@RequestBody Answer body) {
        if (body.username() == null || body.username().isBlank() || body.username().length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Username is required");
        }
        return passkeys.startAuthentication(body.username());
    }

    @PostMapping("/authenticate/finish")
    public Map<String, Object> finishAuthentication(@RequestBody Answer body, HttpServletRequest request,
                                                    HttpServletResponse response) {
        if (body.ceremonyId() == null || body.responseJson() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ceremonyId and responseJson are required");
        }
        String clientIp = clientIpResolver.resolve(request);
        User user = passkeys.finishAuthentication(body.ceremonyId(), body.responseJson()).orElse(null);
        if (user == null) {
            auditLogService.logFailure("unknown", "LOGIN_FAILED", "Invalid passkey assertion", clientIp);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Authentication failed");
        }
        auditLogService.logSuccess(user.getUsername(), "LOGIN", "Passkey", clientIp);
        return loginCompletion.signIn(user, request, response);
    }

    @GetMapping("/credentials")
    public List<PasskeyView> list(Principal principal) {
        return passkeys.list(currentUser(principal)).stream().map(PasskeyView::of).toList();
    }

    @PostMapping("/credentials/{id}/remove")
    public Map<String, String> remove(Principal principal, @PathVariable Long id, @RequestBody Answer body,
                                      HttpServletRequest request) {
        User user = currentUser(principal);
        passwords.require(user, body.password());
        passkeys.remove(user, id);
        auditLogService.logSuccess(user.getUsername(), "WEBAUTHN_REMOVE", "Removed a passkey",
                clientIpResolver.resolve(request));
        return Map.of("message", "Passkey removed");
    }

    private User currentUser(Principal principal) {
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
