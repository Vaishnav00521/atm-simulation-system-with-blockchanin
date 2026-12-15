import { useEffect, useState } from 'react';

const FRESH_FOR_MS = 2000;

/**
 * The ids of items that have just arrived in a list that was already showing, such as a payment
 * a live update brought in, so that they can be marked for a moment. A list that changed
 * wholesale (another page, another filter) has nothing fresh in it.
 */
export const useFresh = (items, idOf = (item) => item.id) => {
  const [previous, setPrevious] = useState(items);
  const [fresh, setFresh] = useState(() => new Set());

  // Compared while rendering, as React recommends for values derived from the last render
  if (items !== previous) {
    setPrevious(items);
    const before = new Set((previous ?? []).map(idOf));
    const arrived = (items ?? []).map(idOf).filter((id) => !before.has(id));
    setFresh(before.size > 0 && arrived.length > 0 && arrived.length <= 3 ? new Set(arrived) : new Set());
  }

  useEffect(() => {
    if (fresh.size === 0) return undefined;
    const timer = setTimeout(() => setFresh(new Set()), FRESH_FOR_MS);
    return () => clearTimeout(timer);
  }, [fresh]);

  return fresh;
};

/** A number that goes up each time `value` changes from one known value to another. */
export const useChangeCount = (value) => {
  const [previous, setPrevious] = useState(value);
  const [count, setCount] = useState(0);
  if (value !== previous) {
    setPrevious(value);
    if (previous !== undefined && value !== undefined) setCount(count + 1);
  }
  return count;
};
