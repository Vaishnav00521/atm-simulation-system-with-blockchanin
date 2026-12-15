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

/** The currency's sign, such as ₹, for a field that takes an amount. */
export const currencySymbol = (currency = 'INR') =>
  new Intl.NumberFormat(currency === 'INR' ? 'en-IN' : 'en-US', { style: 'currency', currency })
    .formatToParts(0).find((part) => part.type === 'currency')?.value ?? currency;
