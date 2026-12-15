import { useEffect, useRef, useState } from 'react';
import { canUse3D } from './capability';

/**
 * Shows `poster` at once, then, when 3D is allowed and the page has painted, loads the scene's
 * code (its own chunk) and fades the live scene in over it. The scene falls back to the poster by
 * itself if it runs slowly or loses its context. Everything is freed when this unmounts.
 *
 * `load` returns a module whose mount(element, options) returns { dispose }. The whole thing is
 * decoration: hidden from screen readers, and no text or control depends on it.
 */
const SceneHost = ({ load, poster, className = 'scene-host' }) => {
  const host = useRef(null);
  const [live, setLive] = useState(false);

  useEffect(() => {
    if (!canUse3D()) return undefined;
    let scene = null;
    let cancelled = false;

    const fallBack = () => {
      scene?.dispose();
      scene = null;
      setLive(false);
    };

    const start = async () => {
      try {
        const module = await load();
        if (cancelled || !host.current) return;
        scene = module.mount(host.current, { onFallback: fallBack, onReady: () => !cancelled && setLive(true) });
      } catch {
        fallBack();
      }
    };

    // After the first paint, so the sign-in form is usable before any 3D is fetched
    const idle = window.requestIdleCallback ?? ((callback) => setTimeout(callback, 250));
    const cancelIdle = window.cancelIdleCallback ?? clearTimeout;
    const waiting = idle(start, { timeout: 1500 });

    return () => {
      cancelled = true;
      cancelIdle(waiting);
      scene?.dispose();
    };
    // The scene is set up once per mount
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <div aria-hidden="true" data-scene={live ? 'live' : 'poster'} className={className}>
      <div className="scene-layer" style={{ opacity: live ? 0 : 1 }} data-testid="scene-poster">{poster}</div>
      <div className="scene-layer" style={{ opacity: live ? 1 : 0 }} ref={host} />
    </div>
  );
};

export default SceneHost;
