import { useEffect } from 'react';

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * Keeps keyboard focus inside `ref` while it is mounted, and gives it back afterwards.
 * Focus already inside (from autoFocus) is left where it is.
 */
export const useFocusTrap = (ref) => {
  useEffect(() => {
    const panel = ref.current;
    if (!panel) return undefined;
    const before = document.activeElement;
    if (!panel.contains(document.activeElement)) {
      (panel.querySelector('[autofocus]') || panel.querySelector(FOCUSABLE) || panel).focus();
    }
    const onKeyDown = (event) => {
      // A dialog opened over this one keeps its own focus
      if (event.key !== 'Tab' || !panel.contains(document.activeElement)) return;
      const items = [...panel.querySelectorAll(FOCUSABLE)].filter((item) => item.offsetParent !== null);
      if (items.length === 0) return;
      const first = items[0];
      const last = items[items.length - 1];
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault();
        last.focus();
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault();
        first.focus();
      }
    };
    panel.addEventListener('keydown', onKeyDown);
    return () => {
      panel.removeEventListener('keydown', onKeyDown);
      if (before instanceof HTMLElement && document.contains(before)) before.focus();
    };
  }, [ref]);
};
