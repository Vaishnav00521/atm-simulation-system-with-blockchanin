package com.global.atm_blockchain.controller;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.global.atm_blockchain.auth.Approvals;
import com.global.atm_blockchain.auth.PasskeyService;
import com.global.atm_blockchain.auth.TwoFactorService;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.exception.ConfirmationFailed;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;

/**
 * Approving a payment or a change of second factor. The answer is an approvalId, which the
 * request it covers sends in the X-Approval header.
 */
@RestController
@RequestMapping("/api/approvals")
public class ApprovalController {

    public static final String HEADER = "X-Approval";

    /** What to approve; {@code code} is for the authenticator app only. */
    public record Request(String type, BigDecimal amount, String recipient, String cronExpression, String code) {}

    public record Answer(String ceremonyId, String responseJson) {}

    private final Approvals approvals;
    private final PasskeyService passkeys;
    private final TwoFactorService twoFactor;
    private final UserRepository users;
    private final AuditLogService audit;
    private final ClientIpResolver clientIpResolver;

    public ApprovalController(Approvals approvals, PasskeyService passkeys, TwoFactorService twoFactor,
                              UserRepository users, AuditLogService audit, ClientIpResolver clientIpResolver) {
        this.approvals = approvals;
        this.passkeys = passkeys;
        this.twoFactor = twoFactor;
        this.users = users;
        this.audit = audit;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/methods")
    public Approvals.Methods methods(Principal principal) {
        return approvals.methods(currentUser(principal));
    }

    /** With a code from the authenticator app: the fallback where there is no passkey. */
    @PostMapping("/totp")
    public Approvals.Granted withCode(Principal principal, @RequestBody Request body, HttpServletRequest http) {
        User user = currentUser(principal);
        Approvals.Terms terms = approvals.terms(body.type(), body.amount(), body.recipient(), body.cronExpression());
        String ip = clientIpResolver.resolve(http);
        try {
            twoFactor.requireAuthenticatorCode(user, body.code());
        } catch (ApiException refused) {
            audit.logFailure(user.getUsername(), "APPROVAL_FAILED", refused.getMessage(), ip);
            // Recorded here, so the exception handler is not to record it a second time
            throw refused instanceof ConfirmationFailed
                    ? new ApiException(refused.getStatus(), refused.getMessage()) : refused;
        }
        return approvals.grant(user, terms, Approvals.Method.TOTP, ip);
    }

    /** The challenge is tied to these terms from the start: they cannot change afterwards. */
    @PostMapping("/passkey/start")
    public ObjectNode startPasskey(Principal principal, @RequestBody Request body) {
        Approvals.Terms terms = approvals.terms(body.type(), body.amount(), body.recipient(), body.cronExpression());
        return passkeys.startApproval(currentUser(principal), terms);
    }

    @PostMapping("/passkey/finish")
    public Approvals.Granted finishPasskey(Principal principal, @RequestBody Answer body, HttpServletRequest http) {
        User user = currentUser(principal);
        String ip = clientIpResolver.resolve(http);
        Approvals.Terms terms;
        try {
            terms = passkeys.finishApproval(user, body.ceremonyId(), body.responseJson());
        } catch (ApiException refused) {
            audit.logFailure(user.getUsername(), "APPROVAL_FAILED", refused.getMessage(), ip);
            throw refused;
        }
        return approvals.grant(user, terms, Approvals.Method.PASSKEY, ip);
    }

    private User currentUser(Principal principal) {
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
