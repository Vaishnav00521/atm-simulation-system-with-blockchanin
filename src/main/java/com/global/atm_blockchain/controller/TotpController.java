package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.auth.TwoFactorService;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.service.TotpService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.Map;

/** Two-factor authentication with an authenticator app. */
@RestController
@RequestMapping("/api/totp")
public class TotpController {

    public record Proof(String password, String code) {}

    private final TwoFactorService twoFactor;
    private final TotpService totpService;
    private final UserRepository userRepository;

    private final Approvals approvals;

    public TotpController(TwoFactorService twoFactor, TotpService totpService, UserRepository userRepository,
                          Approvals approvals) {
        this.approvals = approvals;
        this.twoFactor = twoFactor;
        this.totpService = totpService;
        this.userRepository = userRepository;
    }

    @GetMapping("/status")
    public Map<String, Object> status(Principal principal) {
        User user = currentUser(principal);
        return Map.of("enabled", Boolean.TRUE.equals(user.getTotpEnabled()),
                "recoveryCodesLeft", twoFactor.recoveryCodesLeft(user));
    }

    /** Step 1: a new secret and its QR code URI. Nothing is switched on yet. */
    @PostMapping("/setup")
    public Map<String, String> setup(Principal principal, @RequestBody Proof proof,
                                     @RequestHeader(value = ApprovalController.HEADER, required = false)
                                     String approval) {
        User user = currentUser(principal);
        // Someone with a passkey proves it before a second way of approving appears
        if (!Boolean.TRUE.equals(user.getTotpEnabled()) && approvals.methods(user).passkey()) {
            approvals.consume(user, Approvals.Terms.SECURITY_CHANGE, approval, null);
        }
        String secret = twoFactor.beginSetup(user, proof.password());
        return Map.of("secret", secret, "qrUri", totpService.getQrCodeUri(user.getUsername(), secret));
    }

    /** Step 2: a first code proves the app has the secret. The recovery codes are shown only here. */
    @PostMapping("/verify-setup")
    public Map<String, Object> verifySetup(Principal principal, @RequestBody Proof proof) {
        return Map.of("success", true, "recoveryCodes", twoFactor.enable(currentUser(principal), proof.code()));
    }

    @PostMapping("/disable")
    public Map<String, Boolean> disable(Principal principal, @RequestBody Proof proof) {
        twoFactor.disable(currentUser(principal), proof.password(), proof.code());
        return Map.of("success", true);
    }

    @PostMapping("/recovery-codes")
    public Map<String, Object> recoveryCodes(Principal principal, @RequestBody Proof proof) {
        return Map.of("recoveryCodes",
                twoFactor.regenerateRecoveryCodes(currentUser(principal), proof.password(), proof.code()));
    }

    private User currentUser(Principal principal) {
        return userRepository.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
