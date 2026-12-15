// A tiny store: any code may call toast(), and the one <Toaster /> shows it
let items = [];
let nextId = 0;
const listeners = new Set();
const emit = () => listeners.forEach((listener) => listener());

/** Shows a short message for four seconds. `tone` is 'ok' or 'error'. */
export const toast = (message, tone = 'ok') => {
  nextId += 1;
  const id = nextId;
  items = [...items, { id, message, tone }].slice(-3);
  emit();
  setTimeout(() => {
    items = items.filter((item) => item.id !== id);
    emit();
  }, 4000);
};

export const subscribeToasts = (listener) => {
  listeners.add(listener);
  return () => listeners.delete(listener);
};

export const currentToasts = () => items;
