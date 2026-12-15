import { useEffect, useState } from 'react';
import { useReducedMotion } from 'framer-motion';

/*
 * The motion system: the same durations and curves as tokens.css, for framer-motion.
 * Rules (docs/DESIGN.md): only transform and opacity move; arrivals ease out, departures are
 * shorter and ease in; nothing animates toward a value the server has not confirmed; with motion
 * turned off, movement becomes a fade of at most 120 ms.
 */
export const duration = { instant: 0.09, quick: 0.16, base: 0.24, slow: 0.48 };
export const ease = {
  out: [0.22, 1, 0.36, 1],
  in: [0.55, 0, 1, 0.45],
  inOut: [0.65, 0, 0.35, 1],
};
export const spring = { type: 'spring', stiffness: 260, damping: 26 };

/** False when the visitor asked for less motion. Read it before any movement that is decoration. */
export const useMotionAllowed = () => !useReducedMotion();

/** True on a device with a fine pointer that can hover: tilt and glare only there. */
export const useFinePointer = () => {
  const [fine, setFine] = useState(() => typeof window !== 'undefined'
    && window.matchMedia?.('(hover: hover) and (pointer: fine)').matches);
  useEffect(() => {
    const query = window.matchMedia?.('(hover: hover) and (pointer: fine)');
    if (!query) return undefined;
    const change = () => setFine(query.matches);
    query.addEventListener('change', change);
    return () => query.removeEventListener('change', change);
  }, []);
  return fine;
};

const fade = { duration: 0.12 };

/** Page change: rises 8 px and sharpens from a slight blur. */
export const pageVariants = (allowed) => (allowed
  ? {
    initial: { opacity: 0, y: 8, filter: 'blur(4px)' },
    // Ends with no filter at all: any filter would make fixed-position children scroll with the page
    animate: { opacity: 1, y: 0, filter: 'blur(0px)', transition: { duration: duration.slow, ease: ease.out }, transitionEnd: { filter: 'none' } },
    exit: { opacity: 0, transition: { duration: duration.quick, ease: ease.in } },
  }
  : { initial: { opacity: 0 }, animate: { opacity: 1, transition: fade }, exit: { opacity: 0, transition: fade } });

/** Dialogs: a slight perspective as they open. */
export const dialogVariants = (allowed) => (allowed
  ? {
    initial: { opacity: 0, scale: 0.96, rotateX: 6, y: 12 },
    animate: { opacity: 1, scale: 1, rotateX: 0, y: 0, transition: { duration: duration.base, ease: ease.out } },
    exit: { opacity: 0, scale: 0.98, y: 6, transition: { duration: duration.quick, ease: ease.in } },
  }
  : { initial: { opacity: 0 }, animate: { opacity: 1, transition: fade }, exit: { opacity: 0, transition: fade } });

/** Lists: 30 ms between items, for the first eight; the rest arrive with the eighth. */
export const stagger = (index) => Math.min(index, 8) * 0.03;

/** Steps that turn sideways, like pages. `direction` is 1 forward and -1 back. */
export const stepVariants = (allowed) => (allowed
  ? {
    initial: (direction) => ({ opacity: 0, x: 24 * direction, rotateY: -8 * direction }),
    animate: { opacity: 1, x: 0, rotateY: 0, transition: { duration: duration.base, ease: ease.out } },
    exit: (direction) => ({ opacity: 0, x: -16 * direction, transition: { duration: duration.quick, ease: ease.in } }),
  }
  : { initial: { opacity: 0 }, animate: { opacity: 1, transition: fade }, exit: { opacity: 0, transition: fade } });
