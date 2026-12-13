/*
 * The signed-in user and their access token, held in memory only. A reload restores
 * them from the refresh cookie, which scripts cannot read.
 */
let current = null; // { token, username, antiPhishingPhrase, totpEnabled }

const listeners = new Set();
const otherTabs = typeof BroadcastChannel === 'function' ? new BroadcastChannel('atm-auth') : null;

const publish = (next) => {
  current = next;
  listeners.forEach((listener) => listener());
};

export const getSession = () => current;

export const subscribe = (listener) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

export const setSession = ({ token, username, antiPhishingPhrase, totpEnabled }) =>
  publish({ token, username, antiPhishingPhrase, totpEnabled });

export const updateSession = (changes) => {
  if (current) publish({ ...current, ...changes });
};

export const clearSession = ({ everyTab = false } = {}) => {
  publish(null);
  if (everyTab) otherTabs?.postMessage('signed-out');
};

otherTabs?.addEventListener('message', (event) => {
  if (event.data === 'signed-out') publish(null);
});
