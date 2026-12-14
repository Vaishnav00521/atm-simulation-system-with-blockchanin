import { useState } from 'react';
import api from '../api/axiosClient';
import { approvalHeader } from './useApproval';
import { duringPasskeyPrompt } from './passkeyPrompt';

const fromBase64Url = (value) => {
  const padding = '='.repeat((4 - (value.length % 4)) % 4);
  const raw = window.atob((value + padding).replace(/-/g, '+').replace(/_/g, '/'));
  return Uint8Array.from(raw, (char) => char.charCodeAt(0)).buffer;
};

const toBase64Url = (buffer) => {
  const binary = String.fromCharCode(...new Uint8Array(buffer));
  return window.btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=/g, '');
};

const withBuffers = (credentials) => (credentials ?? []).map((c) => ({ ...c, id: fromBase64Url(c.id) }));

/** The JSON form of a credential, as the server's WebAuthn library reads it. */
const serialise = (credential, fields) => JSON.stringify({
  id: credential.id,
  rawId: toBase64Url(credential.rawId),
  type: credential.type,
  response: Object.fromEntries(
    fields
      .filter((field) => credential.response[field])
      .map((field) => [field, toBase64Url(credential.response[field])]),
  ),
  clientExtensionResults: credential.getClientExtensionResults(),
});

const messageOf = (error, fallback) => {
  if (error.cancelled) return '';
  if (error.name === 'NotAllowedError') return 'The passkey request was cancelled or timed out.';
  if (error.name === 'InvalidStateError') return 'This device already has a passkey for this account.';
  return error.response?.data?.message || fallback;
};

/** Registering and signing in with passkeys (Touch ID, Windows Hello, security keys). */
export const useWebAuthn = () => {
  const isSupported = typeof window.PublicKeyCredential === 'function';
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const run = async (ceremony, fallback) => {
    setLoading(true);
    setError('');
    try {
      return await ceremony();
    } catch (err) {
      setError(messageOf(err, fallback));
      return null;
    } finally {
      setLoading(false);
    }
  };

  // Where the account already has a second factor, the server asks for it first
  const registerPasskey = (password, label, withApproval) => run(async () => {
    const { data } = await withApproval({ type: 'CHANGE_SECURITY' }, (approvalId) =>
      api.post('/api/auth/webauthn/register/start', { password }, approvalHeader(approvalId)));
    const credential = await duringPasskeyPrompt(() => navigator.credentials.create({
      publicKey: {
        ...data.publicKey,
        challenge: fromBase64Url(data.publicKey.challenge),
        user: { ...data.publicKey.user, id: fromBase64Url(data.publicKey.user.id) },
        excludeCredentials: withBuffers(data.publicKey.excludeCredentials),
      },
    }));
    const finished = await api.post('/api/auth/webauthn/register/finish', {
      ceremonyId: data.ceremonyId,
      responseJson: serialise(credential, ['attestationObject', 'clientDataJSON']),
      label,
    });
    return finished.data;
  }, 'Passkey registration failed.');

  const authenticateWithPasskey = (username) => run(async () => {
    const { data } = await api.post('/api/auth/webauthn/authenticate/start', { username });
    const assertion = await duringPasskeyPrompt(() => navigator.credentials.get({
      publicKey: {
        ...data.publicKey,
        challenge: fromBase64Url(data.publicKey.challenge),
        allowCredentials: withBuffers(data.publicKey.allowCredentials),
      },
    }));
    const finished = await api.post('/api/auth/webauthn/authenticate/finish', {
      ceremonyId: data.ceremonyId,
      responseJson: serialise(assertion, ['authenticatorData', 'clientDataJSON', 'signature', 'userHandle']),
    });
    return finished.data;
  }, 'Passkey sign-in failed.');

  /** Resolves to an approvalId for exactly these terms, or null. */
  const approveWithPasskey = (terms) => run(async () => {
    const { data } = await api.post('/api/approvals/passkey/start', terms);
    const assertion = await duringPasskeyPrompt(() => navigator.credentials.get({
      publicKey: {
        ...data.publicKey,
        challenge: fromBase64Url(data.publicKey.challenge),
        allowCredentials: withBuffers(data.publicKey.allowCredentials),
      },
    }));
    const finished = await api.post('/api/approvals/passkey/finish', {
      ceremonyId: data.ceremonyId,
      responseJson: serialise(assertion, ['authenticatorData', 'clientDataJSON', 'signature', 'userHandle']),
    });
    return finished.data.approvalId;
  }, 'The passkey approval failed.');

  return { isSupported, loading, error, registerPasskey, authenticateWithPasskey, approveWithPasskey };
};
