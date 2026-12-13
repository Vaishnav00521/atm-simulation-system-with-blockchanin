package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Asks a signed-in user to prove again who they are before a sensitive change. */
@Component
public class PasswordConfirmation {

    private final PasswordEncoder passwordEncoder;
    private final RateLimits limits;
    // Compared against when there is no such user, so that both cases take the same time
    private final String dummyHash;

    public PasswordConfirmation(PasswordEncoder passwordEncoder, RateLimits limits) {
        this.passwordEncoder = passwordEncoder;
        this.limits = limits;
        this.dummyHash = passwordEncoder.encode(Tokens.random());
    }

    public boolean matches(User user, String password) {
        boolean usable = password != null
                && password.getBytes(StandardCharsets.UTF_8).length <= PasswordPolicy.MAX_BYTES;
        boolean matched = usable
                && passwordEncoder.matches(password, user == null ? dummyHash : user.getPassword());
        return user != null && matched;
    }

    /** 403 rather than 401: the session is fine, the confirmation is not. */
    public void require(User user, String password) {
        limits.beginConfirmation(user.getUsername());
        if (!matches(user, password)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Incorrect password");
        }
        limits.confirmationSucceeded(user.getUsername());
    }
}
