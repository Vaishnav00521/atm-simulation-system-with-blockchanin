import { useOutletContext } from 'react-router-dom';
import { useIntegrationEvents } from '../../api/integration';
import { errorMessage } from '../../api/errors';
import { formatTime } from '../../lib/format';
import { useGlobal } from '../../context/preferences';
import FlowStage from '../../components/connection/FlowStage';
import { EVENT_STATUS, kindLabel } from '../../components/connection/labels';
import Amount from '../../components/ui/Amount';
import Badge from '../../components/ui/Badge';
import Card from '../../components/ui/Card';
import EmptyState from '../../components/ui/EmptyState';

const dueflowSays = (state, retrying) => {
  if (state === 'PAUSED') return 'Paused by you';
  if (state === 'ERROR' || retrying > 0) return 'Not answering';
  if (state === 'SYNCING') return 'Receiving';
  return 'Connected';
};

/** Screen 3: the pipeline, with the last few payments beside it in words. */
const LiveFlowScreen = () => {
  const { link } = useOutletContext();
  const { privacyMode } = useGlobal();
  // Asked again every few seconds: a live message is the quick way, this is the sure one
  const query = useIntegrationEvents({ linkId: link.linkId, size: 8, live: true });
  const events = query.data?.events;
  const retrying = events?.filter((event) => event.status === 'RETRYING').length ?? 0;

  return (
    <div className="space-y-6">
      <Card as="section" aria-label="Live flow" className="obsidian p-6 sm:p-10">
        <FlowStage events={events} state={link.state} dueflowSays={dueflowSays(link.state, retrying)} />
      </Card>

      {query.error && <p role="alert" className="note note-error">{errorMessage(query.error)}</p>}

      <section aria-labelledby="recent-title" className="space-y-3">
        <h2 id="recent-title" className="font-display text-lg text-ivory">Latest payments</h2>
        {events?.length === 0 && (
          <Card><EmptyState title="Nothing sent yet">Make a payment, or deposit some play money, and watch it travel.</EmptyState></Card>
        )}
        <ul aria-label="Latest payments" className="divide-y divide-line rounded-card border border-line bg-noir-1/60">
          {(events ?? []).slice(0, 6).map((event) => {
            const status = EVENT_STATUS[event.status] ?? { label: event.status, tone: 'neutral' };
            return (
              <li key={event.eventId} className="grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-1 px-4 py-3 sm:grid-cols-[9rem_1fr_auto_auto]">
                <span className="font-medium text-ivory">{kindLabel(event.kind)}</span>
                <span className="numerals order-last col-span-2 text-xs text-ivory-3 sm:order-none sm:col-span-1">{formatTime(event.occurredAt)}</span>
                <Amount value={event.amount} currency={event.currency} hidden={privacyMode} className="text-ivory" />
                <Badge tone={status.tone} className="justify-self-end">{status.label}</Badge>
              </li>
            );
          })}
        </ul>
      </section>
    </div>
  );
};

export default LiveFlowScreen;
