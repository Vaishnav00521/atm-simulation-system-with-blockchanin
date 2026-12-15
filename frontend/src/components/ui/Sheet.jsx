import { useRef } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'framer-motion';
import { X } from 'lucide-react';
import { duration, ease, useMotionAllowed } from '../../design/motion';
import { useFocusTrap } from '../../design/useFocusTrap';

/**
 * A panel that slides in from the right on wide screens and up from the bottom on phones.
 * Rendered while open. Escape and the close button call `onClose`.
 */
const Sheet = ({ title, onClose, children, closeLabel = 'Close panel' }) => {
  const allowed = useMotionAllowed();
  const panel = useRef(null);
  useFocusTrap(panel);
  const wide = typeof window !== 'undefined' && window.matchMedia?.('(min-width: 640px)').matches;
  const from = allowed ? (wide ? { x: 48, opacity: 0 } : { y: 64, opacity: 0 }) : { opacity: 0 };

  const onKeyDown = (event) => {
    if (event.key !== 'Escape') return;
    event.stopPropagation();
    onClose();
  };

  return createPortal(
    <div className="fixed inset-0 z-[150] flex items-end justify-end bg-black/60 backdrop-blur-sm sm:items-stretch" onKeyDown={onKeyDown}>
      <button type="button" aria-hidden="true" tabIndex={-1} className="absolute inset-0 cursor-default" onClick={onClose} />
      <motion.div
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-label={title}
        initial={from}
        animate={{ x: 0, y: 0, opacity: 1, transition: { duration: allowed ? duration.base : 0.12, ease: ease.out } }}
        className="glass glass-edge relative flex max-h-[92vh] w-full flex-col rounded-t-dialog sm:max-h-none sm:w-[440px] sm:rounded-none sm:rounded-l-dialog"
      >
        <div className="flex items-center justify-between gap-3 border-b border-line px-6 py-4">
          <h2 className="font-display text-xl text-ivory">{title}</h2>
          <button type="button" onClick={onClose} aria-label={closeLabel} className="btn btn-ghost btn-icon btn-sm">
            <X size={18} aria-hidden="true" />
          </button>
        </div>
        <div className="custom-scrollbar flex-1 overflow-y-auto px-6 py-5">{children}</div>
      </motion.div>
    </div>,
    document.body,
  );
};

export default Sheet;
