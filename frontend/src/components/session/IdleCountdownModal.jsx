import React from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { Clock, LogOut } from 'lucide-react';
import { WARNING_SECONDS } from '../../hooks/useIdleTimeout';
import Dialog from '../ui/Dialog';

const RADIUS = 52;
const ROUND = 2 * Math.PI * RADIUS;

/**
 * The warning before the automatic sign-out: a ring drains with the seconds left. It stays
 * until it is answered; keyboard users start on "Stay Logged In".
 *
 * Props: show, countdown (seconds left), onStayLoggedIn(), onLogout().
 */
const IdleCountdownModal = ({ show, countdown, onStayLoggedIn, onLogout }) => {
  const left = Math.max(0, countdown / WARNING_SECONDS);

  return (
    <AnimatePresence>
      {show && (
        <Dialog label="Session Expiring" z="z-[400]" className="max-w-sm text-center">
          <h2 className="font-display text-3xl text-ivory">Session Expiring</h2>
          <p className="mt-2 text-sm text-ivory-2">
            You&apos;ve been inactive. Your session will be terminated for security.
          </p>

          <div className="relative mx-auto my-7 h-32 w-32">
            <svg className="h-32 w-32 -rotate-90" viewBox="0 0 120 120" aria-hidden="true">
              <circle cx="60" cy="60" r={RADIUS} fill="none" stroke="rgba(255,255,255,0.07)" strokeWidth="6" />
              <motion.circle
                cx="60" cy="60" r={RADIUS}
                fill="none"
                stroke={left > 0.34 ? 'var(--gold)' : 'var(--garnet)'}
                strokeWidth="6"
                strokeLinecap="round"
                strokeDasharray={ROUND}
                animate={{ strokeDashoffset: ROUND * (1 - left) }}
                transition={{ duration: 1, ease: 'linear' }}
                style={{ filter: 'drop-shadow(0 0 8px rgba(216,183,110,0.4))' }}
              />
            </svg>
            <div className="absolute inset-0 flex flex-col items-center justify-center">
              <span className="numerals font-display text-4xl text-ivory" aria-live="off">{countdown}</span>
              <span className="text-[10px] uppercase tracking-widest text-ivory-3">seconds</span>
            </div>
          </div>

          <div className="flex flex-col gap-3">
            <button type="button" autoFocus onClick={onStayLoggedIn} className="btn btn-gold btn-lg w-full">
              <Clock size={18} aria-hidden="true" /> Stay Logged In
            </button>
            <button type="button" onClick={onLogout} className="btn btn-ghost w-full text-ivory-2 hover:text-garnet">
              <LogOut size={16} aria-hidden="true" /> Logout Now
            </button>
          </div>
        </Dialog>
      )}
    </AnimatePresence>
  );
};

export default IdleCountdownModal;
