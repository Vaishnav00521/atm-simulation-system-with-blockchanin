import { useState } from 'react';
import { Link, useOutletContext } from 'react-router-dom';
import { Pause, Play, Unplug } from 'lucide-react';
import { disconnect, refreshIntegration, setPaused } from '../../api/integration';
import { errorMessage } from '../../api/errors';
import { formatTime } from '../../lib/format';
import { stateOf } from '../../components/connection/labels';
import Button from '../../components/ui/Button';
import Card from '../../components/ui/Card';
import Dialog from '../../components/ui/Dialog';

const Fact = ({ label, children }) => (
  <div>
    <dt className="eyebrow">{label}</dt>
    <dd className="mt-1 text-sm text-ivory">{children}</dd>
  </div>
);

const Count = ({ label, value, tone }) => (
  <div className="rounded-card border border-line bg-white/[0.02] p-4">
    <p className={`numerals font-display text-3xl ${tone}`}>{value ?? 0}</p>
    <p className="mt-1 text-sm text-ivory-2">{label}</p>
  </div>
);

/** Screen 2: how the link is doing, and the three things a person can do about it. */
const StatusScreen = () => {
  const { link } = useOutletContext();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState('');
  const [confirming, setConfirming] = useState(false);
  const state = stateOf(link.state);
  const paused = link.state === 'PAUSED';
  const counts = link.counts ?? {};

  const run = async (action) => {
    setBusy(true);
    setProblem('');
    try {
      await action();
      await refreshIntegration();
    } catch (error) {
      setProblem(errorMessage(error));
    } finally {
      setBusy(false);
    }
  };

  const end = () => run(async () => {
    await disconnect(link.linkId);
    setConfirming(false);
  });

  return (
    <div className="space-y-6">
      <Card as="section" aria-label="State of the link" className="space-y-5 p-6 sm:p-8">
        <p role="status" className="text-lg text-ivory">{state.says}</p>
        {link.problem && <p role="alert" className="note note-error">{link.problem}</p>}
        <dl className="grid gap-5 sm:grid-cols-3">
          <Fact label="Connected since">{formatTime(link.connectedAt)}</Fact>
          <Fact label="Last delivery">{formatTime(link.lastSyncAt)}</Fact>
          <Fact label="Shared">
            {link.scopes?.includes('BALANCE') ? 'Payments and balance after each' : 'Payments only'}
          </Fact>
        </dl>
      </Card>

      <section aria-label="Payments sent" className="grid gap-3 sm:grid-cols-3">
        <Count label="Delivered" value={counts.delivered} tone="text-jade" />
        <Count label="Waiting to be tried again" value={counts.retrying} tone="text-ochre" />
        <Count label="Failed" value={counts.failed} tone="text-garnet" />
      </section>
      {counts.failed > 0 && (
        <p className="note note-warn">
          {counts.failed} could not be delivered. <Link to="../history?status=FAILED" className="underline underline-offset-2">Open the history</Link> and choose Retry.
        </p>
      )}

      {problem && <p role="alert" className="note note-error">{problem}</p>}

      <div className="flex flex-wrap gap-3">
        <Button onClick={() => run(() => setPaused(link.linkId, !paused))} disabled={busy || link.state === 'PENDING'}>
          {paused ? <Play size={16} aria-hidden="true" /> : <Pause size={16} aria-hidden="true" />} {paused ? 'Resume' : 'Pause'}
        </Button>
        <Button variant="danger" onClick={() => setConfirming(true)} disabled={busy}>
          <Unplug size={16} aria-hidden="true" /> Disconnect
        </Button>
      </div>
      <p className="text-xs text-ivory-3">
        Pausing keeps your payments and sends them when you resume. Disconnecting stops everything and tells Dueflow;
        what it has already received stays with it.
      </p>

      {confirming && (
        <Dialog label="Disconnect from Dueflow" onClose={() => setConfirming(false)}>
          <h2 className="font-display text-xl text-ivory">Disconnect from Dueflow?</h2>
          <p className="mt-2 text-sm text-ivory-2">
            Nothing more will be sent. Payments still waiting are dropped. To share again you would start over and approve it again.
          </p>
          <div className="mt-5 flex flex-wrap justify-end gap-3">
            <Button variant="ghost" onClick={() => setConfirming(false)}>Keep it</Button>
            <Button variant="danger" onClick={end} disabled={busy}>Disconnect</Button>
          </div>
        </Dialog>
      )}
    </div>
  );
};

export default StatusScreen;
