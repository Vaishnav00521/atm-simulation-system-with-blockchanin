// Authenticator codes (RFC 6238: SHA-1, 30 seconds, 6 digits), so that a test account can approve.
import { hmac } from 'k6/crypto';

const ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ234567';

export function currentStep() {
  return Math.floor(Date.now() / 30000);
}

export function totp(secret, step) {
  const counter = new Uint8Array(8);
  let rest = step;
  for (let i = 7; i >= 0; i--) {
    counter[i] = rest % 256;
    rest = Math.floor(rest / 256);
  }
  const mac = hmac('sha1', fromBase32(secret), counter.buffer, 'hex');
  const offset = parseInt(mac.slice(-1), 16);
  const value = parseInt(mac.slice(offset * 2, offset * 2 + 8), 16) & 0x7fffffff;
  return String(value % 1000000).padStart(6, '0');
}

function fromBase32(text) {
  const bytes = [];
  let bits = 0;
  let buffer = 0;
  for (const letter of text.replace(/=+$/, '').toUpperCase()) {
    buffer = ((buffer << 5) | ALPHABET.indexOf(letter)) & 0xffff;
    bits += 5;
    if (bits >= 8) {
      bits -= 8;
      bytes.push((buffer >> bits) & 0xff);
    }
  }
  return new Uint8Array(bytes).buffer;
}
