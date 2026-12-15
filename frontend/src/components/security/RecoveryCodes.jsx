import { useState } from 'react';
import { motion } from 'framer-motion';
import { CheckCircle2, Copy, Eye, EyeOff } from 'lucide-react';
import { useMotionAllowed } from '../../design/motion';

/** Shown once: the server keeps only hashes of these. Hidden until asked for, so that nobody reads them over a shoulder. */
const RecoveryCodes = ({ codes }) => {
  const allowed = useMotionAllowed();
  const [shown, setShown] = useState(false);
  const [copied, setCopied] = useState(false);

  const copy = async () => {
    await navigator.clipboard.writeText(codes.join('\n'));
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  return (
    <div className="space-y-3">
      <p className="note note-warn font-medium">
        Save these recovery codes somewhere safe. Each works once if you lose your phone,
        and they will not be shown again.
      </p>
      <ul data-testid="recovery-codes" className="grid grid-cols-1 gap-2 font-mono text-sm text-gold-light sm:grid-cols-2">
        {codes.map((code) => (
          // Revealed codes sharpen from a blur rather than popping in
          <motion.li
            key={`${code}-${shown}`}
            initial={allowed && shown ? { filter: 'blur(6px)', opacity: 0.4 } : false}
            animate={{ filter: 'blur(0px)', opacity: 1, transitionEnd: { filter: 'none' } }}
            transition={{ duration: 0.36 }}
            className="rounded-input border border-line bg-noir px-3 py-2 tracking-wider"
          >
            {shown ? code : code.replace(/[^-]/g, '*')}
          </motion.li>
        ))}
      </ul>
      <div className="flex flex-wrap gap-2">
        <button type="button" onClick={() => setShown(!shown)} className="btn btn-glass btn-sm">
          {shown ? <><EyeOff size={14} aria-hidden="true" /> Hide codes</> : <><Eye size={14} aria-hidden="true" /> Show codes</>}
        </button>
        <button type="button" onClick={copy} className="btn btn-glass btn-sm">
          {copied ? <><CheckCircle2 size={14} aria-hidden="true" className="text-jade" /> Copied</> : <><Copy size={14} aria-hidden="true" /> Copy codes</>}
        </button>
      </div>
    </div>
  );
};

export default RecoveryCodes;
