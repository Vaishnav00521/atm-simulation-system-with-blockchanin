import { useState, useEffect, useCallback } from 'react';
import { passkeyPromptOpen } from './passkeyPrompt';

// Anything that shows someone is there. Listened for on the way down (capture), because a
// panel that scrolls does not pass its scroll events up to the window
const ACTIVITY = ['mousemove', 'mousedown', 'keydown', 'touchstart', 'touchmove', 'wheel', 'scroll'];
const LISTEN = { capture: true, passive: true };

/**
 * The privacy shield: covers the screen when the window loses focus or the tab is hidden, and
 * after two minutes without keyboard, mouse, touch or scrolling. Only `unlock` lifts it.
 *
 *   const { privacyActive, unlock } = useSecurityShield();
 */
export const useSecurityShield = (timeoutMs = 120_000) => {
  const [privacyActive, setPrivacyActive] = useState(false);

  const lock = useCallback(() => setPrivacyActive(true), []);
  const unlock = useCallback(() => setPrivacyActive(false), []);

  useEffect(() => {
    let inactivityTimer;

    const resetTimer = () => {
      clearTimeout(inactivityTimer);
      inactivityTimer = setTimeout(lock, timeoutMs);
    };
    const handleBlur = () => {
      if (!passkeyPromptOpen()) lock();
    };
    const handleVisibility = () => {
      if (document.hidden) lock();
    };

    window.addEventListener('blur', handleBlur);
    document.addEventListener('visibilitychange', handleVisibility);
    ACTIVITY.forEach((event) => window.addEventListener(event, resetTimer, LISTEN));
    resetTimer();

    return () => {
      window.removeEventListener('blur', handleBlur);
      document.removeEventListener('visibilitychange', handleVisibility);
      ACTIVITY.forEach((event) => window.removeEventListener(event, resetTimer, LISTEN));
      clearTimeout(inactivityTimer);
    };
  }, [lock, timeoutMs]);

  return { privacyActive, lock, unlock };
};
