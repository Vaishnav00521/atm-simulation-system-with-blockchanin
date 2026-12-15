/** What the link's states and the events' kinds and statuses are called on screen, and in words how bad each is. */

export const STATES = {
  PENDING: { label: 'Waiting for the code', tone: 'ochre', says: 'The code has been made but not yet entered in Dueflow.' },
  CONNECTED: { label: 'Connected', tone: 'jade', says: 'Everything is delivered. Nothing is waiting.' },
  SYNCING: { label: 'Sending', tone: 'gold', says: 'Some payments are being sent to Dueflow.' },
  PAUSED: { label: 'Paused', tone: 'neutral', says: 'You paused it. Payments are kept and go out when you resume.' },
  ERROR: { label: 'Needs attention', tone: 'garnet', says: 'Some payments could not be delivered, or Dueflow is not answering.' },
  DISCONNECTED: { label: 'Disconnected', tone: 'neutral', says: 'The link has ended. Nothing more is sent.' },
};

export const KINDS = {
  DEPOSIT: 'Deposit',
  WITHDRAWAL: 'Withdrawal',
  TRANSFER_OUT: 'Transfer sent',
  TRANSFER_IN: 'Transfer received',
};

/** Money coming in, as Dueflow counts it. */
export const MONEY_IN = new Set(['DEPOSIT', 'TRANSFER_IN']);

export const EVENT_STATUS = {
  DELIVERED: { label: 'Delivered', tone: 'jade' },
  RETRYING: { label: 'Retrying', tone: 'ochre' },
  FAILED: { label: 'Failed', tone: 'garnet' },
};

export const kindLabel = (kind) => KINDS[kind] ?? kind;
export const stateOf = (state) => STATES[state] ?? { label: state, tone: 'neutral', says: '' };

/** "in 25 seconds", "in 3 minutes", or "now" for a time that has come. */
export const untilText = (iso, now = Date.now()) => {
  if (!iso) return '';
  const seconds = Math.round((Date.parse(iso) - now) / 1000);
  if (seconds <= 5) return 'now';
  if (seconds < 90) return `in ${seconds} seconds`;
  if (seconds < 5400) return `in ${Math.round(seconds / 60)} minutes`;
  return `in ${Math.round(seconds / 3600)} hours`;
};
