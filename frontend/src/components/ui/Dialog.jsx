import { useRef } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'framer-motion';
import { dialogVariants, useMotionAllowed } from '../../design/motion';
import { useFocusTrap } from '../../design/useFocusTrap';

/**
 * A modal dialog over a dimmed, blurred page. Rendered while open; it opens with a slight
 * perspective. `label` names it for screen readers (or `labelledBy`, an id inside it).
 * Escape calls `onClose` and goes no further, so a dialog under it stays open.
 */
const Dialog = ({ label, labelledBy, onClose, children, className = '', z = 'z-[200]', tone = 'glass' }) => {
  const allowed = useMotionAllowed();
  const panel = useRef(null);
  useFocusTrap(panel);

  const onKeyDown = (event) => {
    if (event.key !== 'Escape' || !onClose) return;
    event.stopPropagation();
    onClose();
  };

  return createPortal(
    <div className={`fixed inset-0 ${z} flex items-center justify-center overflow-y-auto bg-black/70 p-4 backdrop-blur-md [perspective:1200px]`} onKeyDown={onKeyDown}>
      <motion.div
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-label={labelledBy ? undefined : label}
        aria-labelledby={labelledBy}
        tabIndex={-1}
        variants={dialogVariants(allowed)}
        initial="initial"
        animate="animate"
        className={`relative my-auto w-full max-w-md rounded-dialog p-6 sm:p-7 outline-none ${tone === 'glass' ? 'glass glass-edge' : 'surface shadow-e4'} ${className}`}
      >
        {children}
      </motion.div>
    </div>,
    document.body,
  );
};

export default Dialog;
