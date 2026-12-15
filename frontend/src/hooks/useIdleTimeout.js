import { useCallback, useEffect, useRef, useState } from 'react';

// Signed out after nine and a half idle minutes: within the ten the server allows
const IDLE_MS = 9 * 60_000;
export const WARNING_SECONDS = 30;
const WARNING_MS = WARNING_SECONDS * 1000;
// Shared between tabs, so that a quiet tab does not sign out someone working in another
const ACTIVITY_KEY = 'atm_last_activity';
const EVENTS = ['mousemove', 'mousedown', 'keydown', 'touchstart', 'touchmove', 'wheel', 'scroll'];
// Capture, because a panel that scrolls does not pass its scroll events up to the window
const LISTEN = { capture: true, passive: true };

/**
 * Calls onTimeout after that long without input, warning for the last part of it, and
 * onActivity while there is input.
 * Time is read from the clock, so throttled background tabs stay accurate.
 * Once the warning is due, input no longer counts: only resetTimer or signing out answers it.
 * Otherwise moving the mouse towards "Logout Now" would close the warning.
 *
 * Returns: { showCountdown, countdown, resetTimer }
 */
export const useIdleTimeout = (enabled, onTimeout, onActivity) => {
  const [countdown, setCountdown] = useState(null);
  const lastWrite = useRef(0);

  const resetTimer = useCallback(() => {
    const now = Date.now();
    if (now - lastWrite.current > 1000) {
      lastWrite.current = now;
      localStorage.setItem(ACTIVITY_KEY, String(now));
      onActivity?.();
    }
  }, [onActivity]);

  useEffect(() => {
    if (!enabled) return undefined;

    lastWrite.current = 0;
    resetTimer();
    const onInput = () => {
      if (Date.now() - Number(localStorage.getItem(ACTIVITY_KEY) || 0) < IDLE_MS) resetTimer();
    };
    EVENTS.forEach((e) => window.addEventListener(e, onInput, LISTEN));

    const tick = setInterval(() => {
      const idle = Date.now() - Number(localStorage.getItem(ACTIVITY_KEY) || 0);
      if (idle >= IDLE_MS + WARNING_MS) {
        clearInterval(tick);
        setCountdown(null);
        onTimeout();
      } else {
        setCountdown(idle >= IDLE_MS ? Math.ceil((IDLE_MS + WARNING_MS - idle) / 1000) : null);
      }
    }, 1000);

    return () => {
      clearInterval(tick);
      EVENTS.forEach((e) => window.removeEventListener(e, onInput, LISTEN));
      // Signed out: a warning left over must not show at the next sign-in
      setCountdown(null);
    };
  }, [enabled, onTimeout, resetTimer]);

  const dismiss = useCallback(() => {
    lastWrite.current = 0;
    resetTimer();
    setCountdown(null);
  }, [resetTimer]);

  return { showCountdown: enabled && countdown !== null, countdown: countdown ?? WARNING_MS / 1000, resetTimer: dismiss };
};
