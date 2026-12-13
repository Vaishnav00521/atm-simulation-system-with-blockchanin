package com.global.atm_blockchain.auth;

import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** The library's view of the stored users and credentials. */
@Component
class YubicoCredentials implements CredentialRepository {

    private final UserRepository users;
    private final PasskeyRepository passkeys;

    YubicoCredentials(UserRepository users, PasskeyRepository passkeys) {
        this.users = users;
        this.passkeys = passkeys;
    }

    @Override
    public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String username) {
        return passkeys.findByUsername(username).stream()
                .map(passkey -> PublicKeyCredentialDescriptor.builder()
                        .id(new ByteArray(passkey.getCredentialId()))
                        .build())
                .collect(Collectors.toSet());
    }

    @Override
    public Optional<ByteArray> getUserHandleForUsername(String username) {
        return users.findByUsername(username).map(User::getWebauthnUserHandle).map(ByteArray::new);
    }

    @Override
    public Optional<String> getUsernameForUserHandle(ByteArray userHandle) {
        return users.findByWebauthnUserHandle(userHandle.getBytes()).map(User::getUsername);
    }

    @Override
    public Optional<RegisteredCredential> lookup(ByteArray credentialId, ByteArray userHandle) {
        return passkeys.findByCredentialId(credentialId.getBytes())
                .filter(passkey -> Arrays.equals(passkey.getUser().getWebauthnUserHandle(), userHandle.getBytes()))
                .map(YubicoCredentials::registered);
    }

    @Override
    public Set<RegisteredCredential> lookupAll(ByteArray credentialId) {
        return passkeys.findByCredentialId(credentialId.getBytes()).stream()
                .map(YubicoCredentials::registered)
                .collect(Collectors.toSet());
    }

    private static RegisteredCredential registered(Passkey passkey) {
        return RegisteredCredential.builder()
                .credentialId(new ByteArray(passkey.getCredentialId()))
                .userHandle(new ByteArray(passkey.getUser().getWebauthnUserHandle()))
                .publicKeyCose(new ByteArray(passkey.getPublicKey()))
                .signatureCount(passkey.getSignCount())
                .build();
    }
}
