/**
 * Whether this device should get the WebGL scene rather than its poster: WebGL 2 works, motion
 * is not turned off, data saving is off and, where the browser says, there are 4 GB of memory.
 */
export const canUse3D = () => {
  if (typeof window === 'undefined') return false;
  if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return false;
  if (navigator.connection?.saveData) return false;
  if (navigator.deviceMemory !== undefined && navigator.deviceMemory < 4) return false;
  try {
    const probe = document.createElement('canvas').getContext('webgl2');
    probe?.getExtension('WEBGL_lose_context')?.loseContext();
    return Boolean(probe);
  } catch {
    return false;
  }
};
