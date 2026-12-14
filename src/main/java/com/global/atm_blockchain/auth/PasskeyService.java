package com.global.atm_blockchain.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.global.atm_blockchain.config.properties.WebAuthnProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.util.JwtUtil;
import com.yubico.webauthn.*;
import com.yubico.webauthn.data.*;
import com.yubico.webauthn.exception.AssertionFailedException;
import com.yubico.webauthn.exception.RegistrationFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Registering and using passkeys. A passkey replaces both the password and the
 * authenticator code, so the authenticator must verify the person (PIN or biometric).
 */
@Service
public class PasskeyService {

    private static final Logger log = LoggerFactory.getLogger(PasskeyService.class);
    private static final Duration CHALLENGE_LIFETIME = Duration.ofMinutes(5);
    private static final int MAX_PASSKEYS = 10;

    private record Registration(String username, PublicKeyCredentialCreationOptions options) {}

    private record Approval(String username, AssertionRequest request, Approvals.Terms terms) {}

    private final UserRepository users;
    private final PasskeyRepository passkeys;
    private final JwtUtil jwtUtil;
    private final ObjectMapper json;
    private final RelyingParty relyingParty;
    private final ChallengeStore<Registration> registrations =
            new ChallengeStore<>(CHALLENGE_LIFETIME, System::nanoTime);
    private final ChallengeStore<AssertionRequest> assertions =
            new ChallengeStore<>(CHALLENGE_LIFETIME, System::nanoTime);
    private final ChallengeStore<Approval> approvals =
            new ChallengeStore<>(CHALLENGE_LIFETIME, System::nanoTime);

    PasskeyService(UserRepository users, PasskeyRepository passkeys, YubicoCredentials credentials,
                   WebAuthnProperties properties, JwtUtil jwtUtil, ObjectMapper json) {
        this.users = users;
        this.passkeys = passkeys;
        this.jwtUtil = jwtUtil;
        this.json = json;
        this.relyingParty = RelyingParty.builder()
                .identity(RelyingPartyIdentity.builder().id(properties.rpId()).name(properties.rpName()).build())
                .credentialRepository(credentials)
                .origins(Set.copyOf(properties.origins()))
                .build();
    }

    /** Options for navigator.credentials.create, with the id to send back with the answer. */
    public ObjectNode startRegistration(User user) {
        if (passkeys.findByUser_IdOrderById(user.getId()).size() >= MAX_PASSKEYS) {
            throw new ApiException(HttpStatus.CONFLICT, "Remove a passkey before adding another");
        }
        if (user.getWebauthnUserHandle() == null) {
            user.setWebauthnUserHandle(Tokens.randomBytes(32));
            users.save(user);
        }
        PublicKeyCredentialCreationOptions options = relyingParty.startRegistration(StartRegistrationOptions.builder()
                .user(UserIdentity.builder()
                        .name(user.getUsername())
                        .displayName(user.getUsername())
                        .id(new ByteArray(user.getWebauthnUserHandle()))
                        .build())
                .authenticatorSelection(AuthenticatorSelectionCriteria.builder()
                        .residentKey(ResidentKeyRequirement.PREFERRED)
                        .userVerification(UserVerificationRequirement.REQUIRED)
                        .build())
                .build());
        try {
            return ceremony(registrations.put(new Registration(user.getUsername(), options)),
                    options.toCredentialsCreateJson());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public Passkey finishRegistration(User user, String ceremonyId, String responseJson, String label) {
        Registration pending = registrations.take(ceremonyId)
                .filter(registration -> registration.username().equals(user.getUsername()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "Registration request expired or not found. Please try again."));
        try {
            RegistrationResult result = relyingParty.finishRegistration(FinishRegistrationOptions.builder()
                    .request(pending.options())
                    .response(PublicKeyCredential.parseRegistrationResponseJson(responseJson))
                    .build());
            return passkeys.saveAndFlush(new Passkey(user, result.getKeyId().getId().getBytes(),
                    result.getPublicKeyCose().getBytes(), result.getSignatureCount(), labelOrDefault(label)));
        } catch (RegistrationFailedException | IOException | DataIntegrityViolationException
                 | IllegalArgumentException e) {
            log.warn("Passkey registration rejected", e);
            throw new ApiException(HttpStatus.BAD_REQUEST, "Failed to finish registration");
        }
    }

    /**
     * Options for navigator.credentials.get. A name with no passkeys, known or not, gets a
     * made-up credential, so that asking reveals nothing about the account.
     */
    public ObjectNode startAuthentication(String username) {
        String canonical = users.findByUsername(username).map(User::getUsername).orElse(username);
        AssertionRequest request = relyingParty.startAssertion(StartAssertionOptions.builder()
                .username(canonical)
                .userVerification(UserVerificationRequirement.REQUIRED)
                .build());
        try {
            ObjectNode options = ceremony(assertions.put(request), request.toCredentialsGetJson());
            if (passkeys.findByUsername(canonical).isEmpty()) {
                ArrayNode allowed = ((ObjectNode) options.get("publicKey")).putArray("allowCredentials");
                allowed.addObject()
                        .put("type", "public-key")
                        .put("id", new ByteArray(jwtUtil.keyedHash("passkey|" + canonical)).getBase64Url());
            }
            return options;
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The user who proved possession of one of their passkeys, if anyone did. */
    public Optional<User> finishAuthentication(String ceremonyId, String responseJson) {
        AssertionRequest request = assertions.take(ceremonyId).orElse(null);
        return request == null ? Optional.empty() : verify(request, responseJson).map(Passkey::getUser);
    }

    /** A challenge for one of this user's passkeys, to approve exactly these terms. */
    public ObjectNode startApproval(User user, Approvals.Terms terms) {
        if (passkeys.findByUser_IdOrderById(user.getId()).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "You have no passkey");
        }
        AssertionRequest request = relyingParty.startAssertion(StartAssertionOptions.builder()
                .username(user.getUsername())
                .userVerification(UserVerificationRequirement.REQUIRED)
                .build());
        try {
            return ceremony(approvals.put(new Approval(user.getUsername(), request, terms)),
                    request.toCredentialsGetJson());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The terms that were approved, if this user's passkey signed the challenge made for them. */
    public Approvals.Terms finishApproval(User user, String ceremonyId, String responseJson) {
        Approval pending = approvals.take(ceremonyId)
                .filter(approval -> approval.username().equals(user.getUsername()))
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "The approval request expired. Please try again."));
        boolean own = responseJson != null && verify(pending.request(), responseJson)
                .filter(passkey -> passkey.getUser().getId().equals(user.getId()))
                .isPresent();
        if (!own) {
            throw new ApiException(HttpStatus.FORBIDDEN, "The passkey was not accepted");
        }
        return pending.terms();
    }

    private Optional<Passkey> verify(AssertionRequest request, String responseJson) {
        try {
            AssertionResult result = relyingParty.finishAssertion(FinishAssertionOptions.builder()
                    .request(request)
                    .response(PublicKeyCredential.parseAssertionResponseJson(responseJson))
                    .build());
            if (!result.isSuccess()) {
                return Optional.empty();
            }
            return passkeys.findByCredentialId(result.getCredential().getCredentialId().getBytes()).map(passkey -> {
                passkey.used(result.getSignatureCount());
                passkeys.save(passkey);
                return passkey;
            });
        } catch (AssertionFailedException | IOException | IllegalArgumentException | IllegalStateException e) {
            log.warn("Passkey authentication rejected", e);
            return Optional.empty();
        }
    }

    public List<Passkey> list(User user) {
        return passkeys.findByUser_IdOrderById(user.getId());
    }

    public void remove(User user, Long passkeyId) {
        passkeys.delete(requireOwn(user, passkeyId));
    }

    /** Someone else's passkey looks the same as a missing one. */
    public Passkey requireOwn(User user, Long passkeyId) {
        return passkeys.findByIdAndUser_Id(passkeyId, user.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Passkey not found"));
    }

    private ObjectNode ceremony(String ceremonyId, String optionsJson) throws JsonProcessingException {
        ObjectNode options = (ObjectNode) json.readTree(optionsJson);
        options.put("ceremonyId", ceremonyId);
        return options;
    }

    private static String labelOrDefault(String label) {
        if (label == null || label.isBlank()) {
            return "Passkey";
        }
        String trimmed = label.strip();
        return trimmed.length() <= 100 ? trimmed : trimmed.substring(0, 100);
    }
}
