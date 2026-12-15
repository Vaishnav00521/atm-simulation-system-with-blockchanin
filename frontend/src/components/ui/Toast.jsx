import { useSyncExternalStore } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { CheckCircle2, AlertTriangle } from 'lucide-react';
import { useMotionAllowed } from '../../design/motion';
import { currentToasts, subscribeToasts } from '../../lib/toast';

/** Where toasts appear; read out politely by screen readers. */
const Toaster = () => {
  const shown = useSyncExternalStore(subscribeToasts, currentToasts);
  const allowed = useMotionAllowed();
  return (
    <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-24 z-[500] flex flex-col items-center gap-2 px-4 lg:bottom-6">
      <AnimatePresence>
        {shown.map((item) => (
          <motion.p
            key={item.id}
            initial={allowed ? { opacity: 0, y: 12, scale: 0.98 } : { opacity: 0 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, transition: { duration: 0.16 } }}
            className="glass flex items-center gap-2 rounded-full px-4 py-2.5 text-sm text-ivory"
          >
            {item.tone === 'error'
              ? <AlertTriangle size={16} className="text-garnet" aria-hidden="true" />
              : <CheckCircle2 size={16} className="text-jade" aria-hidden="true" />}
            {item.message}
          </motion.p>
        ))}
      </AnimatePresence>
    </div>
  );
};

export default Toaster;
