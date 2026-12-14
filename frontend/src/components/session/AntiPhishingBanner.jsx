import React, { useState } from 'react';
import { motion, AnimatePresence } from 'framer-motion';
import { ShieldCheck, Eye, EyeOff } from 'lucide-react';
import { useAuth } from '../../context/authContext';

/**
 * The user's security phrase, shown here and on the sign-in screen before the password,
 * so that a copied website (which does not know it) can be told apart.
 */
const AntiPhishingBanner = () => {
  const [visible, setVisible] = useState(true);
  const phrase = useAuth().user?.antiPhishingPhrase;

  if (!phrase) return null;

  return (
    <motion.div
      initial={{ opacity: 0, height: 0 }}
      animate={{ opacity: 1, height: 'auto' }}
      className="mx-4 mb-3"
    >
      <div className="bg-emerald-500/5 border border-emerald-500/15 rounded-xl px-3 py-2 flex items-center gap-2 group">
        <ShieldCheck size={12} className="text-emerald-500 shrink-0" />
        <div className="flex-1 min-w-0">
          <p className="text-[9px] text-zinc-600 uppercase tracking-widest font-bold">
            Your Security Phrase
          </p>
          <p className="text-[11px] text-emerald-400 font-bold truncate flex items-center gap-1">
            {visible ? phrase : '••••••••••'}
          </p>
        </div>
        <button
          onClick={() => setVisible((v) => !v)}
          className="text-zinc-600 hover:text-emerald-400 transition-colors shrink-0"
          title={visible ? 'Hide phrase' : 'Show phrase'}
        >
          {visible ? <EyeOff size={12} /> : <Eye size={12} />}
        </button>
      </div>
    </motion.div>
  );
};

export default AntiPhishingBanner;
