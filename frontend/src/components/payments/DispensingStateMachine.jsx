import React, { useEffect, useState } from 'react';
import { motion } from 'framer-motion';
import { Banknote, CheckCircle2, Clock, Download, Loader2, XCircle } from 'lucide-react';

const DISPENSING_MS = 1500;

/**
 * The ATM's progress overlay. It follows the real request: nothing is shown as done
 * until the server says so. Only the cash dispensing afterwards is for show.
 *
 * It says Processing, Success or Failed. `status` is 'pending', 'done', 'error', or 'unknown'
 * when the bank has not answered, which stays Processing. Give it a new `key` for each operation.
 */
const DispensingStateMachine = ({ title, amount, status, error, reference, dispenses, onClose, onReceipt }) => {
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
    view = { icon: <XCircle size={40} className="text-red-400" />, heading: 'Failed', text: error };
  } else if (status === 'unknown') {
    view = {
      icon: <Clock size={40} className="text-amber-400" />,
      heading: 'Processing',
      text: 'The bank has not confirmed this yet. Check your history before trying again. Sending the same request again from this page will not pay twice.',
    };
  } else if (status === 'pending') {
    view = { icon: <Loader2 size={40} className="text-blue-400 animate-spin" />, heading: 'Processing', text: 'Waiting for the bank to record it…' };
  } else if (dispensing) {
    view = { icon: <Banknote size={40} className="text-emerald-400 animate-bounce" />, heading: 'Success', text: 'Dispensing cash. Simulated: this is a demonstration ATM.' };
  } else {
    view = { icon: <CheckCircle2 size={40} className="text-emerald-400" />, heading: 'Success', text: reference };
  }

  return (
    <div className="fixed inset-0 z-[300] flex items-center justify-center bg-black/90 backdrop-blur-md p-4">
      <motion.div
        role="dialog"
        aria-modal="true"
        aria-label={title}
        initial={{ scale: 0.9, y: 30 }}
        animate={{ scale: 1, y: 0 }}
        className="bg-zinc-950 border border-zinc-800 rounded-3xl p-8 max-w-md w-full shadow-2xl text-center space-y-5"
      >
        <div>
          <p className="text-xs font-bold text-zinc-600 uppercase tracking-widest mb-2">{title}</p>
          <p className="text-2xl font-black text-white">{amount}</p>
        </div>
        <div className="flex justify-center">{view.icon}</div>
        <div aria-live="polite">
          <h3 className="text-lg font-bold text-white mb-1">{view.heading}</h3>
          <p className="text-sm text-zinc-500 break-words">{view.text}</p>
        </div>
        {finished && (
          <div className="flex gap-3">
            {status === 'done' && onReceipt && (
              <button onClick={onReceipt} className="flex-1 bg-zinc-900 hover:bg-zinc-800 border border-zinc-700 text-white font-bold py-3 rounded-xl flex items-center justify-center gap-2 text-sm">
                <Download size={16} /> Receipt
              </button>
            )}
            <button onClick={onClose} className="flex-1 bg-emerald-600 hover:bg-emerald-500 text-white font-bold py-3 rounded-xl text-sm">
              Close
            </button>
          </div>
        )}
      </motion.div>
    </div>
  );
};

export default DispensingStateMachine;
