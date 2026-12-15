import React from 'react';
import { Snowflake } from 'lucide-react';
import { useFreeze } from '../../hooks/useFreeze';
import { formatTime } from '../../lib/format';
import { useControls } from '../../api/queries';

/**
 * Stopping money from leaving, in Settings. Deliberately plain, like the security phrase: solid,
 * never glass and never animated, so that it cannot be mistaken for decoration.
 */
export const FreezePanel = () => {
  const freeze = useFreeze();
  const controls = useControls();
  // Switched off: no new freezes, but one already set can always be lifted
  if (!controls.freeze && !freeze.frozen) return null;
  return (
    <div id="security-freeze" tabIndex={-1} className="scroll-mt-6 space-y-4 rounded-card border border-line bg-noir/60 p-5 outline-none">
      <div>
        <h3 className="flex items-center gap-2 font-medium text-ivory"><Snowflake size={18} aria-hidden="true" className="text-gold" /> Freeze payments</h3>
        <p className="mt-1 text-sm text-ivory-2">
          One tap stops money leaving this account: withdrawals, transfers and scheduled payments. Money sent to you
          still arrives. Unfreezing needs your passkey or authenticator code, so a stolen session cannot undo it.
        </p>
      </div>
      {freeze.frozen ? (
        <div role="status" className="space-y-3 rounded-xl border border-garnet/50 bg-garnet/10 p-4">
          <p className="font-medium text-garnet">Payments are frozen{freeze.frozenAt ? ` since ${formatTime(freeze.frozenAt)}` : ''}.</p>
          <button type="button" onClick={freeze.unfreeze} disabled={freeze.busy} className="btn btn-glass">Unfreeze payments</button>
        </div>
      ) : (
        <button type="button" onClick={freeze.freeze} disabled={freeze.busy || freeze.loading} className="btn btn-danger">
          <Snowflake size={16} aria-hidden="true" /> Freeze payments
        </button>
      )}
      {freeze.problem && <p role="alert" className="note note-error">{freeze.problem}</p>}
      {freeze.dialog}
    </div>
  );
};

/** The same switch for the phone menu, where Settings is further away. */
export const FreezeMenuButton = () => {
  const freeze = useFreeze();
  const controls = useControls();
  if (!controls.freeze && !freeze.frozen) return null;
  return (
    <div>
      <button
        type="button"
        onClick={freeze.frozen ? freeze.unfreeze : freeze.freeze}
        disabled={freeze.busy || freeze.loading}
        aria-pressed={Boolean(freeze.frozen)}
        className={`btn w-full ${freeze.frozen ? 'btn-glass' : 'btn-danger'}`}
      >
        <Snowflake size={18} aria-hidden="true" /> {freeze.frozen ? 'Payments frozen: unfreeze' : 'Freeze payments'}
      </button>
      {freeze.problem && <p role="alert" className="note note-error mt-2">{freeze.problem}</p>}
      {freeze.dialog}
    </div>
  );
};

/** On the dashboard while frozen. A solid band, so that nobody wonders why a payment is refused. */
export const FrozenBanner = () => {
  const freeze = useFreeze();
  if (!freeze.frozen) return null;
  return (
    <section aria-label="Payments are frozen" className="flex flex-col gap-3 rounded-card border border-garnet bg-garnet px-5 py-4 text-gold-ink sm:flex-row sm:items-center sm:justify-between">
      <p className="flex items-start gap-3 text-sm font-semibold">
        <Snowflake size={20} aria-hidden="true" className="mt-0.5 shrink-0" />
        <span>Payments are frozen. Money cannot leave this account until you unfreeze it. Money sent to you still arrives.</span>
      </p>
      <button type="button" onClick={freeze.unfreeze} disabled={freeze.busy} className="btn btn-sm shrink-0 border border-gold-ink/40 bg-gold-ink text-ivory hover:bg-noir-2">
        Unfreeze payments
      </button>
      {freeze.problem && <p role="alert" className="text-sm font-semibold sm:basis-full">{freeze.problem}</p>}
      {freeze.dialog}
    </section>
  );
};
