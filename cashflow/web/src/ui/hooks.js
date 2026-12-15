import { useCallback, useEffect, useState, useSyncExternalStore } from 'react';
import { api } from '../api';

/** Loads a GET endpoint; reload() fetches it again. */
export function useLoad(path) {
  const [state, setState] = useState({ path, data: null, error: null });
  const [version, setVersion] = useState(0);
  useEffect(() => {
    let current = true;
    api(path).then(
      (data) => current && setState({ path, data, error: null }),
      (error) => current && setState({ path, data: null, error: error.message }),
    );
    return () => { current = false; };
  }, [path, version]);
  const reload = useCallback(() => setVersion((v) => v + 1), []);
  const stale = state.path !== path;
  return { data: stale ? null : state.data, error: stale ? null : state.error, reload };
}

/** Runs one action at a time and keeps its error to show. */
export function useAction() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const run = async (action) => {
    setBusy(true);
    setError(null);
    try {
      await action();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  };
  return { busy, error, run };
}

export const formValues = (form) => Object.fromEntries(new FormData(form));

const REDUCE = '(prefers-reduced-motion: reduce)';
const FINE = '(hover: hover) and (pointer: fine)';
const media = (query) => (typeof window !== 'undefined' && window.matchMedia ? window.matchMedia(query) : null);
const subscribe = (query) => (callback) => {
  const list = media(query);
  list?.addEventListener('change', callback);
  return () => list?.removeEventListener('change', callback);
};
const subscribeReduce = subscribe(REDUCE);

/** False when the person has asked their device for less motion. */
export const useMotionAllowed = () => !useSyncExternalStore(subscribeReduce, () => Boolean(media(REDUCE)?.matches), () => false);

export const motionAllowed = () => !media(REDUCE)?.matches;

/**
 * A ref for an element that rises into place the first time it scrolls into view. Without
 * IntersectionObserver, or with motion turned off, it is simply shown.
 */
export function useReveal() {
  return useCallback((node) => {
    if (!node) return undefined;
    node.classList.add('reveal');
    if (!motionAllowed() || typeof IntersectionObserver === 'undefined') {
      node.classList.add('in');
      return undefined;
    }
    const watcher = new IntersectionObserver(([entry]) => {
      if (entry.isIntersecting) {
        node.classList.add('in');
        watcher.disconnect();
      }
    }, { rootMargin: '0px 0px -8% 0px' });
    watcher.observe(node);
    return () => watcher.disconnect();
  }, []);
}

/**
 * A ref for a card that tilts up to 6 degrees toward the pointer, with a glare that follows it.
 * Only with a mouse or trackpad and with motion allowed; never on touch screens.
 */
export function useTilt(max = 6) {
  return useCallback((node) => {
    if (!node || !motionAllowed() || !media(FINE)?.matches) return undefined;
    node.classList.add('tilt');
    const move = (event) => {
      const box = node.getBoundingClientRect();
      const x = (event.clientX - box.left) / box.width;
      const y = (event.clientY - box.top) / box.height;
      node.classList.add('tracking');
      node.style.setProperty('--ry', `${((x - 0.5) * 2 * max).toFixed(2)}deg`);
      node.style.setProperty('--rx', `${((0.5 - y) * 2 * max).toFixed(2)}deg`);
      node.style.setProperty('--gx', `${(x * 100).toFixed(1)}%`);
      node.style.setProperty('--gy', `${(y * 100).toFixed(1)}%`);
      node.style.setProperty('--glare', '1');
    };
    const leave = () => {
      node.classList.remove('tracking');
      ['--rx', '--ry'].forEach((name) => node.style.setProperty(name, '0deg'));
      node.style.setProperty('--glare', '0');
    };
    node.addEventListener('pointermove', move);
    node.addEventListener('pointerleave', leave);
    return () => {
      node.removeEventListener('pointermove', move);
      node.removeEventListener('pointerleave', leave);
    };
  }, [max]);
}

/**
 * Rolls a number up from zero to `value` once, over 600 ms. It only ever shows the value the
 * server returned, and the in-between numbers on the way to it; with motion off it shows the
 * value at once. Returns the number to show.
 */
export function useRollOnce(value) {
  const target = Number(value ?? 0);
  const [shown, setShown] = useState(() => (motionAllowed() && target > 0 ? 0 : null));
  useEffect(() => {
    if (shown === null) return undefined;
    let frame = 0;
    const start = performance.now();
    const step = (now) => {
      const t = Math.min(1, (now - start) / 600);
      if (t >= 1) {
        setShown(null);
        return;
      }
      setShown(target * (1 - (1 - t) ** 3));
      frame = requestAnimationFrame(step);
    };
    frame = requestAnimationFrame(step);
    return () => cancelAnimationFrame(frame);
    // Rolls once, on the first value
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  return shown; // null: show the exact value
}

/** Counts how often `value` has changed since the first render (0 at first). */
export function useChangeCount(value) {
  const [state, setState] = useState({ value, count: 0 });
  if (!Object.is(state.value, value)) {
    setState({ value, count: state.count + 1 });
    return state.count + 1;
  }
  return state.count;
}
