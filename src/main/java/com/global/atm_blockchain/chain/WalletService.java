package com.global.atm_blockchain.chain;

import com.global.atm_blockchain.auth.ChallengeStore;
import com.global.atm_blockchain.auth.PasswordConfirmation;
import com.global.atm_blockchain.auth.Tokens;
import com.global.atm_blockchain.config.properties.ChainProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.SignatureException;
import java.time.Duration;
import java.util.Arrays;

/**
 * Links a user's own wallet. Withdrawals only ever go to this address, and it is accepted
 * only with a signature made by its key and the account's password.
 */
@Service
public class WalletService {

    public record Challenge(String challengeId, String message) {}

    private record Pending(Long userId, String message) {}

    private final ChallengeStore<Pending> challenges = new ChallengeStore<>(Duration.ofMinutes(5), System::nanoTime);
    private final UserRepository users;
    private final PasswordConfirmation passwords;
    private final AuditLogService audit;
    private final ChainProperties chain;

    public WalletService(UserRepository users, PasswordConfirmation passwords, AuditLogService audit,
                         ChainProperties chain) {
        this.users = users;
        this.passwords = passwords;
        this.audit = audit;
        this.chain = chain;
    }

    /** The text the wallet is asked to sign. */
    public Challenge challenge(User user) {
        String message = "Global ATM: link this wallet to the account \"" + user.getUsername() + "\".\n"
                + "Signing moves no funds and costs nothing.\n"
                + "Chain ID: " + chain.chainId() + "\n"
                + "Nonce: " + Tokens.random();
        return new Challenge(challenges.put(new Pending(user.getId(), message)), message);
    }

    public String link(User user, String challengeId, String address, String signature, String password,
                       String clientIp) {
        passwords.require(user, password);
        Pending pending = challenges.take(challengeId)
                .filter(challenge -> challenge.userId().equals(user.getId()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "The signing request expired. Please try again."));
        String signer = signerOf(pending.message(), signature);
        if (address == null || !signer.equalsIgnoreCase(address.strip())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The signature was not made by that wallet.");
        }
        String checksummed = Keys.toChecksumAddress(signer);
        user.setWalletAddress(checksummed);
        users.save(user);
        audit.logSuccess(user.getUsername(), "WALLET_LINKED", checksummed, clientIp);
        return checksummed;
    }

    public void unlink(User user, String password, String clientIp) {
        passwords.require(user, password);
        user.setWalletAddress(null);
        users.save(user);
        audit.logSuccess(user.getUsername(), "WALLET_UNLINKED", "Wallet removed", clientIp);
    }

    /* The address that signed the message, as wallets do it (EIP-191 personal_sign). */
    private static String signerOf(String message, String signature) {
        ApiException invalid = new ApiException(HttpStatus.BAD_REQUEST, "Invalid signature.");
        if (signature == null || !signature.matches("0x[0-9a-fA-F]{130}")) {
            throw invalid;
        }
        byte[] bytes = Numeric.hexStringToByteArray(signature);
        byte v = bytes[64] < 27 ? (byte) (bytes[64] + 27) : bytes[64];
        Sign.SignatureData data = new Sign.SignatureData(v,
                Arrays.copyOfRange(bytes, 0, 32), Arrays.copyOfRange(bytes, 32, 64));
        try {
            BigInteger publicKey = Sign.signedPrefixedMessageToKey(message.getBytes(StandardCharsets.UTF_8), data);
            return "0x" + Keys.getAddress(publicKey);
        } catch (SignatureException | RuntimeException e) {
            throw invalid;
        }
    }
}
