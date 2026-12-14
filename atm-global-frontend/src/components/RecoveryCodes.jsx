import { useState } from 'react';
import { CheckCircle2, Copy, Eye, EyeOff } from 'lucide-react';

const BUTTON = 'flex items-center gap-2 bg-zinc-900 border border-zinc-800 hover:bg-zinc-800 text-zinc-300 px-3 py-2 rounded-lg text-xs font-bold';

/** Shown once: the server keeps only hashes of these. Hidden until asked for, so that nobody reads them over a shoulder. */
const RecoveryCodes = ({ codes }) => {
  const [shown, setShown] = useState(false);
  const [copied, setCopied] = useState(false);

  const copy = async () => {
    await navigator.clipboard.writeText(codes.join('\n'));
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  return (
    <div className="space-y-3">
      <p className="text-amber-400 text-sm font-bold">
        Save these recovery codes somewhere safe. Each works once if you lose your phone,
        and they will not be shown again.
      </p>
      <ul data-testid="recovery-codes" className="grid grid-cols-1 sm:grid-cols-2 gap-2 font-mono text-xs text-emerald-400">
        {codes.map((code) => (
          <li key={code} className="bg-black border border-zinc-800 rounded-lg px-3 py-2">{shown ? code : code.replace(/[^-]/g, '*')}</li>
        ))}
      </ul>
      <div className="flex flex-wrap gap-2">
        <button type="button" onClick={() => setShown(!shown)} className={BUTTON}>
          {shown ? <><EyeOff size={14} /> Hide codes</> : <><Eye size={14} /> Show codes</>}
        </button>
        <button type="button" onClick={copy} className={BUTTON}>
          {copied ? <><CheckCircle2 size={14} className="text-emerald-500" /> Copied</> : <><Copy size={14} /> Copy codes</>}
        </button>
      </div>
    </div>
  );
};

export default RecoveryCodes;
