import React, { useEffect, useState } from 'react';
import { motion } from 'framer-motion';
import { Clock, Download, XCircle } from 'lucide-react';
import { useMotionAllowed } from '../../design/motion';
import Dialog from '../ui/Dialog';

const DISPENSING_MS = 1500;
const EASE = [0.22, 1, 0.36, 1];

/** A gold ring that draws itself, then a check: shown only once the bank has said yes. */
const Seal = ({ allowed }) => (
  <svg width="88" height="88" viewBox="0 0 88 88" aria-hidden="true" className="drop-shadow-[0_0_18px_rgba(216,183,110,0.45)]">
    <circle cx="44" cy="44" r="40" fill="rgba(216,183,110,0.06)" stroke="rgba(216,183,110,0.15)" strokeWidth="2" />
    <motion.circle
      cx="44" cy="44" r="40" fill="none" stroke="var(--gold)" strokeWidth="3" strokeLinecap="round"
      initial={allowed ? { pathLength: 0, rotate: -90 } : false}
      animate={{ pathLength: 1, rotate: -90 }}
      transition={{ duration: 0.5, ease: EASE }}
      style={{ originX: '50%', originY: '50%' }}
    />
    <motion.path
      d="M28 45 l11 11 l21 -23" fill="none" stroke="var(--gold-light)" strokeWidth="4" strokeLinecap="round" strokeLinejoin="round"
      initial={allowed ? { pathLength: 0 } : false}
      animate={{ pathLength: 1 }}
      transition={{ duration: 0.3, delay: allowed ? 0.4 : 0, ease: EASE }}
    />
  </svg>
);

/** Notes sliding out of a slot, and a receipt unrolling: drawn in CSS 3D. For show only. */
const CashSlot = ({ allowed }) => (
  <div aria-hidden="true" className="relative mx-auto h-[104px] w-[200px] [perspective:600px]">
    <div className="absolute inset-x-0 top-0 h-5 rounded-lg border border-line-strong bg-gradient-to-b from-noir-3 to-noir shadow-e2">
      <div className="absolute inset-x-6 top-1/2 h-1 -translate-y-1/2 rounded-full bg-black shadow-[inset_0_1px_2px_rgba(0,0,0,0.9)]" />
    </div>
    {[0, 1, 2].map((note) => (
      <motion.div
        key={note}
        initial={allowed ? { y: -60, opacity: 0, rotateX: -30 } : false}
        animate={{ y: note * 6, opacity: 1, rotateX: 0 }}
        transition={{ duration: 0.55, delay: allowed ? 0.15 + note * 0.18 : 0, ease: EASE }}
        className="absolute left-1/2 top-3 h-14 w-[140px] -translate-x-1/2 rounded-md border border-jade/40 bg-gradient-to-br from-[#1f3b30] via-[#244b3c] to-[#173027] shadow-e2"
        style={{ zIndex: 3 - note, marginLeft: -70 }}
      >
        <div className="absolute inset-1.5 rounded-sm border border-jade/25" />
        <div className="absolute left-1/2 top-1/2 h-6 w-6 -translate-x-1/2 -translate-y-1/2 rounded-full border border-jade/40 text-center font-display text-sm leading-6 text-jade">₹</div>
      </motion.div>
    ))}
    <motion.div
      initial={allowed ? { scaleY: 0 } : false}
      animate={{ scaleY: 1 }}
      transition={{ duration: 0.6, delay: allowed ? 0.8 : 0, ease: EASE }}
      style={{ originY: 0 }}
      className="absolute right-0 top-4 h-[84px] w-9 rounded-b-sm bg-[repeating-linear-gradient(180deg,#f3eee3_0_6px,#e6dfd0_6px_7px)] shadow-e2"
    />
  </div>
);

const Spinner = () => (
  <span aria-hidden="true" className="relative grid h-[88px] w-[88px] place-items-center">
    <span className="absolute inset-0 rounded-full border-2 border-gold/15" />
    <span className="absolute inset-0 animate-spin rounded-full border-2 border-transparent border-t-gold" style={{ animationDuration: '1.1s' }} />
    <span className="h-2 w-2 rounded-full bg-gold" />
  </span>
);

/**
 * The ATM's progress overlay. It follows the real request: nothing is shown as done
 * until the server says so. Only the cash dispensing afterwards is for show.
 *
 * It says Processing, Success or Failed. `status` is 'pending', 'done', 'error', or 'unknown'
 * when the bank has not answered, which stays Processing. Give it a new `key` for each operation.
 */
const DispensingStateMachine = ({ title, amount, status, error, reference, dispenses, onClose, onReceipt }) => {
  const allowed = useMotionAllowed();
  const [dispensed, setDispensed] = useState(false);

  useEffect(() => {
    if (status !== 'done' || !dispenses) return undefined;
    const timer = setTimeout(() => setDispensed(true), DISPENSING_MS);
    return () => clearTimeout(timer);
  }, [status, dispenses]);

  const dispensing = status === 'done' && dispenses && !dispensed;
  const finished = status === 'error' || status === 'unknown' || (status === 'done' && !dispensing);

  let view;
  if (status === 'error') {
    view = { icon: <XCircle size={64} strokeWidth={1.5} aria-hidden="true" className="text-garnet" />, heading: 'Failed', text: error };
  } else if (status === 'unknown') {
    view = {
      icon: <Clock size={64} strokeWidth={1.5} aria-hidden="true" className="text-ochre" />,
      heading: 'Processing',
      text: 'The bank has not confirmed this yet. Check your history before trying again. Sending the same request again from this page will not pay twice.',
    };
  } else if (status === 'pending') {
    view = { icon: <Spinner />, heading: 'Processing', text: 'Waiting for the bank to record it…' };
  } else if (dispensing) {
    view = { icon: <CashSlot allowed={allowed} />, heading: 'Success', text: 'Dispensing cash. Simulated: this is a demonstration ATM.' };
  } else {
    view = { icon: <Seal allowed={allowed} />, heading: 'Success', text: reference };
  }

  return (
    <Dialog label={title} onClose={finished ? onClose : undefined} z="z-[300]" className="text-center">
      <p className="eyebrow">{title}</p>
      <p className="numerals mt-2 font-display text-3xl text-ivory">{amount}</p>
      <div className="my-6 flex min-h-[104px] items-center justify-center">{view.icon}</div>
      <div aria-live="polite">
        <h3 className={`font-display text-2xl ${status === 'error' ? 'text-garnet' : status === 'done' ? 'gold-text' : 'text-ivory'}`}>{view.heading}</h3>
        <p className="mt-1 break-words text-sm text-ivory-2">{view.text}</p>
      </div>
      {finished && (
        <motion.div
          initial={allowed ? { opacity: 0, y: 10 } : false}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.3, delay: allowed && status === 'done' ? 0.5 : 0, ease: EASE }}
          className="mt-6 flex gap-3"
        >
          {status === 'done' && onReceipt && (
            <button type="button" onClick={onReceipt} className="btn btn-glass flex-1">
              <Download size={16} aria-hidden="true" /> Receipt
            </button>
          )}
          <button type="button" onClick={onClose} autoFocus className="btn btn-gold flex-1">
            Close
          </button>
        </motion.div>
      )}
    </Dialog>
  );
};

export default DispensingStateMachine;
