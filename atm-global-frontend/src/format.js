const usd = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD' });
const eth = new Intl.NumberFormat('en-US', { minimumFractionDigits: 4, maximumFractionDigits: 8 });

export const formatAmount = (amount, currency) =>
  currency === 'ETH' ? `${eth.format(amount)} ETH` : usd.format(amount);

export const formatTime = (value) =>
  value ? new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : '—';

export const shortHex = (value) => (value ? `${value.slice(0, 6)}…${value.slice(-4)}` : '');
