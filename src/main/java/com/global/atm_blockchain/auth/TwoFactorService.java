package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.exception.ConfirmationFailed;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import com.global.atm_blockchain.service.TotpService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;

/** Turning two-factor authentication on and off, and checking its codes. */
@Service
public class TwoFactorService {

    private static final int RECOVERY_CODES = 10;
    // No 0/O or 1/I/L, so that a code copied by hand is not misread
    private static final String ALPHABET = "23456789abcdefghjkmnpqrstuvwxyz";

    private final TotpService totp;
    private final UserRepository users;
    private final RecoveryCodeRepository recoveryCodes;
    private final PasswordConfirmation passwords;
    private final RateLimits limits;
    private final AuditLogService audit;

    public TwoFactorService(TotpService totp, UserRepository users, RecoveryCodeRepository recoveryCodes,
                            PasswordConfirmation passwords, RateLimits limits, AuditLogService audit) {
        this.totp = totp;
        this.users = users;
        this.recoveryCodes = recoveryCodes;
        this.passwords = passwords;
        this.limits = limits;
        this.audit = audit;
    }

    /** True if the code is right and has not been used before. */
    @Transactional
    public boolean acceptCode(User user, String code) {
        if (user.getTotpSecret() == null || code == null || !code.strip().matches("\\d{6}")) {
            return false;
        }
        OptionalLong step = totp.matchingStep(user.getTotpSecret(), Integer.parseInt(code.strip()));
        return step.isPresent() && users.useTotpStep(user.getId(), step.getAsLong()) == 1;
    }

    @Transactional
    public boolean acceptRecoveryCode(User user, String code) {
        if (code == null) {
            return false;
        }
        return recoveryCodes.spend(user.getId(), Tokens.hash(normalise(code)), LocalDateTime.now()) == 1;
    }

    public long recoveryCodesLeft(User user) {
        return recoveryCodes.countByUserIdAndUsedAtIsNull(user.getId());
    }

    /** Issues a secret. Two-factor stays off until a code made from it has been checked. */
    public String beginSetup(User user, String password) {
        // Issuing a new secret would switch 2FA off, so refuse while it is on
        requireEnabled(user, false);
        passwords.require(user, password);
        String secret = totp.generateSecret();
        user.setTotpSecret(secret); // encrypted by the column converter
        user.setTotpEnabled(false);
        users.save(user);
        return secret;
    }

    @Transactional
    public List<String> enable(User user, String code) {
        requireEnabled(user, false);
        if (user.getTotpSecret() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Start the setup first");
        }
        requireCode(user, code);
        user.setTotpEnabled(true);
        users.save(user);
        audit.logSuccess(user.getUsername(), "TOTP_ENABLED", "Two-factor authentication enabled", "system");
        return newRecoveryCodes(user);
    }

    @Transactional
    public void disable(User user, String password, String code) {
        requireEnabled(user, true);
        passwords.require(user, password);
        requireCodeOrRecoveryCode(user, code);
        user.setTotpEnabled(false);
        user.setTotpSecret(null);
        users.saveAndFlush(user);
        users.clearTotpStep(user.getId());
        recoveryCodes.deleteAllFor(user.getId());
        audit.logSuccess(user.getUsername(), "TOTP_DISABLED", "Two-factor authentication disabled", "system");
    }

    @Transactional
    public List<String> regenerateRecoveryCodes(User user, String password, String code) {
        requireEnabled(user, true);
        passwords.require(user, password);
        requireCode(user, code);
        audit.logSuccess(user.getUsername(), "TOTP_RECOVERY_CODES", "Recovery codes replaced", "system");
        return newRecoveryCodes(user);
    }

    private List<String> newRecoveryCodes(User user) {
        recoveryCodes.deleteAllFor(user.getId());
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            StringBuilder code = new StringBuilder();
            for (byte b : Tokens.randomBytes(16)) {
                if (code.length() % 5 == 4) {
                    code.append('-');
                }
                code.append(ALPHABET.charAt((b & 0xff) % ALPHABET.length()));
            }
            codes.add(code.toString());
            recoveryCodes.save(new RecoveryCode(user.getId(), Tokens.hash(normalise(code.toString()))));
        }
        return codes;
    }

    /** A code from the app itself: a recovery code is for signing in, not for approving. */
    @Transactional
    public void requireAuthenticatorCode(User user, String code) {
        requireEnabled(user, true);
        requireCode(user, code);
    }

    private void requireCode(User user, String code) {
        limits.beginConfirmation(user.getUsername());
        if (!acceptCode(user, code)) {
            throw new ConfirmationFailed("Invalid or already used code");
        }
        limits.confirmationSucceeded(user.getUsername());
    }

    @Transactional
    public void requireCodeOrRecoveryCode(User user, String code) {
        limits.beginConfirmation(user.getUsername());
        if (!acceptCode(user, code) && !acceptRecoveryCode(user, code)) {
            throw new ConfirmationFailed("Invalid or already used code");
        }
        limits.confirmationSucceeded(user.getUsername());
    }

    private static void requireEnabled(User user, boolean enabled) {
        if (Boolean.TRUE.equals(user.getTotpEnabled()) != enabled) {
            throw new ApiException(HttpStatus.CONFLICT, enabled
                    ? "Two-factor authentication is not enabled."
                    : "Two-factor authentication is already enabled.");
        }
    }

    private static String normalise(String code) {
        return code.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }
}
