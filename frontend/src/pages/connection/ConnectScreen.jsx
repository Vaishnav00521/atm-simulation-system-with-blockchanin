import { useEffect, useState } from 'react';
import { Navigate, useNavigate, useOutletContext } from 'react-router-dom';
import { motion } from 'framer-motion';
import { Check, Copy, ExternalLink, ShieldCheck } from 'lucide-react';
import { createLink, disconnect, refreshIntegration } from '../../api/integration';
import { errorMessage } from '../../api/errors';
import { useApproval } from '../../hooks/useApproval';
import { duration, ease, useMotionAllowed } from '../../design/motion';
import { toast } from '../../lib/toast';
import Button from '../../components/ui/Button';
import Card from '../../components/ui/Card';

const BUSINESS_APP_URL = import.meta.env.VITE_CASHFLOW_URL?.trim();

/** Seconds left until a time, counting down. */
const useSecondsLeft = (iso) => {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (!iso) return undefined;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [iso]);
  return iso ? Math.max(0, Math.round((Date.parse(iso) - now) / 1000)) : 0;
};

const Choice = ({ id, checked, disabled, onChange, title, children }) => (
  <label htmlFor={id} className={`flex items-start gap-3 rounded-card border p-4 ${checked ? 'border-gold/40 bg-gold/[0.04]' : 'border-line bg-white/[0.02]'} ${disabled ? '' : 'cursor-pointer'}`}>
    <input id={id} type="checkbox" checked={checked} disabled={disabled} onChange={onChange} className="mt-1 h-5 w-5 shrink-0 accent-[#D8B76E]" />
    <span className="min-w-0">
      <span className="block font-medium text-ivory">{title}</span>
      <span className="mt-0.5 block text-sm text-ivory-2">{children}</span>
    </span>
  </label>
);

/** The one-time code, in two groups of four. The characters settle in one after another. */
const CodeDisplay = ({ code }) => {
  const allowed = useMotionAllowed();
  const [copied, setCopied] = useState(false);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(code);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      toast('Could not copy. Select the code and copy it by hand.', 'error');
    }
  };
  return (
    <div className="flex flex-wrap items-center gap-4">
      <p data-testid="linking-code" className="numerals flex gap-1 font-display text-4xl tracking-widest text-gold sm:text-5xl">
        {/* Read out one character at a time; the big characters below are for the eyes */}
        <span className="sr-only">Your code: {code.split('').join(' ')}</span>
        {code.split('').map((character, index) => (
          <motion.span
            key={`${character}-${index}`}
            aria-hidden="true"
            initial={allowed ? { opacity: 0, y: 14 } : false}
            animate={{ opacity: 1, y: 0, transition: { delay: index * 0.05, duration: duration.base, ease: ease.out } }}
            className={index === 3 ? 'mr-4' : ''}
          >
            {character}
          </motion.span>
        ))}
      </p>
      <Button size="sm" onClick={copy} aria-label="Copy the code">
        {copied ? <Check size={16} aria-hidden="true" /> : <Copy size={16} aria-hidden="true" />} {copied ? 'Copied' : 'Copy'}
      </Button>
    </div>
  );
};

/**
 * Screen 1: consent, and the code. What is shared is chosen here, nothing is shared before the
 * person has approved it, and the code is shown once.
 */
const ConnectScreen = () => {
  const { link, code, setCode } = useOutletContext();
  const navigate = useNavigate();
  const { withApproval, dialog } = useApproval();
  const [balance, setBalance] = useState(false);
  const [understood, setUnderstood] = useState(false);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState('');
  const secondsLeft = useSecondsLeft(code?.expiresAt);

  // Connected while this screen was open: the code has done its work
  const connected = link && link.state !== 'PENDING' && link.state !== 'DISCONNECTED';
  useEffect(() => {
    if (connected && code) setCode(null);
  }, [connected, code, setCode]);

  if (connected && !code) return <Navigate to="../live" replace />;

  const start = async () => {
    setBusy(true);
    setProblem('');
    try {
      const scopes = balance ? ['TRANSACTIONS', 'BALANCE'] : ['TRANSACTIONS'];
      const made = await withApproval(
        { type: 'CHANGE_SECURITY', note: 'Share your payments with Dueflow' },
        (approvalId) => createLink(scopes, approvalId),
      );
      setCode(made);
      await refreshIntegration();
    } catch (error) {
      if (!error.cancelled) setProblem(errorMessage(error));
    } finally {
      setBusy(false);
    }
  };

  const startAgain = async () => {
    setBusy(true);
    setProblem('');
    try {
      await disconnect(link.linkId);
      setCode(null);
      await refreshIntegration();
    } catch (error) {
      setProblem(errorMessage(error));
    } finally {
      setBusy(false);
    }
  };

  // A code was made: show it, once
  if (link?.state === 'PENDING') {
    const expired = code && secondsLeft === 0;
    return (
      <Card className="space-y-6 p-6 sm:p-8" aria-labelledby="connect-code-title" as="section">
        <div>
          <p className="eyebrow">Step 2 of 2</p>
          <h2 id="connect-code-title" className="mt-1 font-display text-2xl text-ivory">Enter this code in Dueflow</h2>
        </div>
        {code && !expired ? (
          <>
            <CodeDisplay code={code.code} />
            <p role="timer" aria-live="off" className="numerals text-sm text-ivory-2">
              Works once, for {Math.floor(secondsLeft / 60)}:{String(secondsLeft % 60).padStart(2, '0')} more. We do not keep it, so it cannot be shown again.
            </p>
            <ol className="list-decimal space-y-1 pl-5 text-sm text-ivory-2">
              <li>Open Dueflow and choose your business.</li>
              <li>Go to Settings, then Demo Bank link, and type the code.</li>
              <li>This screen changes by itself once Dueflow has it.</li>
            </ol>
            {BUSINESS_APP_URL && (
              <a href={BUSINESS_APP_URL} target="_blank" rel="noopener noreferrer" className="btn btn-glass w-fit">
                Open Dueflow <ExternalLink size={14} aria-hidden="true" />
              </a>
            )}
          </>
        ) : (
          <p className="text-sm text-ivory-2">
            {expired ? 'The code has expired.' : 'The code is no longer on this screen.'} Nothing has been shared. Start again to get a new one.
          </p>
        )}
        <div role="status" className="flex items-center gap-2 text-sm text-ivory-2">
          <span aria-hidden="true" className="h-2 w-2 animate-[pulse-dot_2.4s_ease-in-out_infinite] rounded-full bg-ochre" /> Waiting for Dueflow…
        </div>
        {problem && <p role="alert" className="note note-error">{problem}</p>}
        <Button onClick={startAgain} disabled={busy}>{code && !expired ? 'Cancel' : 'Start again'}</Button>
        {dialog}
      </Card>
    );
  }

  return (
    <Card as="section" aria-labelledby="connect-title" className="space-y-6 p-6 sm:p-8">
      <div>
        <p className="eyebrow">Step 1 of 2</p>
        <h2 id="connect-title" className="mt-1 font-display text-2xl text-ivory">Choose what Dueflow may see</h2>
        <p className="mt-2 max-w-2xl text-sm text-ivory-2">
          Dueflow is a separate app for business owners. If you link it, each payment you make here is sent to it
          as it happens, so your cash flow stays current without typing anything twice. Nothing is shared until
          you approve this.
        </p>
      </div>

      <fieldset className="space-y-3">
        <legend className="field-label">Shared</legend>
        <Choice id="share-transactions" checked disabled title="Your payments">
          The kind (deposit, withdrawal, transfer), the amount and the time. Always shared once linked.
        </Choice>
        <Choice id="share-balance" checked={balance} onChange={(event) => setBalance(event.target.checked)} title="Your balance after each payment">
          Optional. Lets Dueflow show how much you had left. Off unless you tick it.
        </Choice>
      </fieldset>

      <div className="rounded-card border border-line bg-white/[0.02] p-4 text-sm text-ivory-2">
        <p className="flex items-center gap-2 font-medium text-ivory"><ShieldCheck size={18} aria-hidden="true" className="text-jade" /> Never shared</p>
        <p className="mt-1">
          The other person in a transfer, any note or reference, your name, receipts, your sign-in details, your
          security log. You can pause or disconnect at any time; what Dueflow already received stays there.
        </p>
      </div>

      <label htmlFor="understood" className="flex cursor-pointer items-start gap-3 text-sm text-ivory">
        <input id="understood" type="checkbox" checked={understood} onChange={(event) => setUnderstood(event.target.checked)} className="mt-0.5 h-5 w-5 shrink-0 accent-[#D8B76E]" />
        <span>I understand what is shared and with whom, and that I can stop it at any time.</span>
      </label>

      {problem && <p role="alert" className="note note-error">{problem}</p>}

      <div className="flex flex-wrap items-center gap-3">
        <Button variant="gold" size="lg" onClick={start} disabled={!understood || busy}>
          {busy ? 'Waiting…' : 'Approve and get my code'}
        </Button>
        <Button variant="ghost" onClick={() => navigate('/dashboard')}>Not now</Button>
      </div>
      <p className="text-xs text-ivory-3">Approving asks for your passkey or authenticator code, because this starts sharing.</p>
      {dialog}
    </Card>
  );
};

export default ConnectScreen;
