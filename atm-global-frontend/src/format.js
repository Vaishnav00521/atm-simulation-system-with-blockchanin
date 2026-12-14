const formatters = new Map();

/** An amount in the bank's currency, which the server names; INR unless it says otherwise. */
export const formatAmount = (amount, currency = 'INR') => {
  if (!formatters.has(currency)) {
    const locale = currency === 'INR' ? 'en-IN' : 'en-US';
    formatters.set(currency, new Intl.NumberFormat(locale, { style: 'currency', currency }));
  }
  return formatters.get(currency).format(amount);
};

export const formatTime = (value) =>
  value ? new Date(value).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' }) : '—';
