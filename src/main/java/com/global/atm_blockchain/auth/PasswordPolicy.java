package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Rules for new accounts: length and obviousness, not character classes. */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 10;
    // BCrypt ignores everything after 72 bytes, and the encoder rejects longer input
    public static final int MAX_BYTES = 72;

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,32}");
    private static final Set<String> COMMON = Set.of(
            "1234567890", "12345678910", "123456789a", "password12", "password123", "password1234",
            "passw0rd123", "qwertyuiop", "qwerty12345", "1q2w3e4r5t", "1qaz2wsx3edc", "iloveyou12",
            "letmein1234", "welcome123", "admin12345", "abcdefghij", "0987654321", "globalatm123");

    private PasswordPolicy() {}

    public static void requireValidUsername(String username) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw invalid("Username must be 3 to 32 letters, digits, dots, dashes or underscores");
        }
    }

    public static void requireAcceptable(String username, String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw invalid("Password must be at least " + MIN_LENGTH + " characters");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw invalid("Password must be at most " + MAX_BYTES + " bytes");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower) || lower.chars().distinct().count() < 4) {
            throw invalid("Password is too easy to guess");
        }
        if (lower.contains(username.toLowerCase(Locale.ROOT))) {
            throw invalid("Password must not contain the username");
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
