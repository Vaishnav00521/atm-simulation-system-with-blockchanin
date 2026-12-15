import React, { useState } from 'react';
import { ShieldCheck, Eye, EyeOff } from 'lucide-react';
import { useAuth } from '../../context/authContext';

/**
 * The user's security phrase, shown here and on the sign-in screen before the password,
 * so that a copied website (which does not know it) can be told apart.
 *
 * Deliberately plain: a solid panel, never glass and never animated, so that it cannot be
 * mistaken for decoration.
 */
const AntiPhishingBanner = () => {
  const [visible, setVisible] = useState(true);
  const phrase = useAuth().user?.antiPhishingPhrase;

  if (!phrase) return null;

  return (
    <div className="flex items-center gap-3 rounded-xl border border-ivory-3/40 bg-noir-2 px-3 py-2.5">
      <ShieldCheck size={16} aria-hidden="true" className="shrink-0 text-jade" />
      <div className="min-w-0 flex-1">
        <p className="text-[11px] font-semibold uppercase tracking-wider text-ivory-3">Your Security Phrase</p>
        <p className="truncate text-base font-semibold text-ivory">{visible ? phrase : '••••••••••'}</p>
      </div>
      <button
        type="button"
        onClick={() => setVisible((v) => !v)}
        className="btn btn-ghost btn-icon btn-sm shrink-0"
        aria-label={visible ? 'Hide phrase' : 'Show phrase'}
        title={visible ? 'Hide phrase' : 'Show phrase'}
      >
        {visible ? <EyeOff size={16} aria-hidden="true" /> : <Eye size={16} aria-hidden="true" />}
      </button>
    </div>
  );
};

export default AntiPhishingBanner;
