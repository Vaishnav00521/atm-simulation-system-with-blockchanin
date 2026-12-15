import { useState } from 'react';
import { useOutletContext, useSearchParams } from 'react-router-dom';
import { ChevronLeft, ChevronRight, RotateCw } from 'lucide-react';
import { refreshIntegration, retryEvent, useIntegrationEvents } from '../../api/integration';
import { errorMessage } from '../../api/errors';
import { formatTime } from '../../lib/format';
import { useGlobal } from '../../context/preferences';
import { EVENT_STATUS, kindLabel, untilText } from '../../components/connection/labels';
import Amount from '../../components/ui/Amount';
import Badge from '../../components/ui/Badge';
import Button from '../../components/ui/Button';
import Card from '../../components/ui/Card';
import EmptyState from '../../components/ui/EmptyState';
import Skeleton from '../../components/ui/Skeleton';

const PAGE_SIZE = 10;
const FILTERS = [
  { value: '', label: 'All' },
  { value: 'DELIVERED', label: 'Delivered' },
  { value: 'RETRYING', label: 'Retrying' },
  { value: 'FAILED', label: 'Failed' },
];

const StatusBadge = ({ status }) => {
  const { label, tone } = EVENT_STATUS[status] ?? { label: status, tone: 'neutral' };
  return <Badge tone={tone}>{label}</Badge>;
};

/** What happened to the event, in a line: when it went, when it will be tried again, or why not. */
const Detail = ({ event }) => {
  if (event.status === 'DELIVERED') return <>Delivered {formatTime(event.deliveredAt)}</>;
  if (event.status === 'RETRYING') {
    return <>Try {event.attempts} of {event.maxAttempts} failed. Next {untilText(event.nextAttemptAt)}.{event.lastError ? ` ${event.lastError}` : ''}</>;
  }
  return <>{event.lastError || 'Could not be delivered.'}</>;
};

/** Screen 5: every payment that was sent, what became of it, and Retry for the ones that failed. */
const HistoryScreen = () => {
  const { link } = useOutletContext();
  const { privacyMode } = useGlobal();
  const [params, setParams] = useSearchParams();
  const status = FILTERS.some((filter) => filter.value === params.get('status')) ? params.get('status') : '';
  const [page, setPage] = useState(0);
  const [busyId, setBusyId] = useState(null);
  const [problem, setProblem] = useState('');
  const query = useIntegrationEvents({ linkId: link.linkId, status, page, size: PAGE_SIZE });
  const events = query.data?.events ?? [];
  const total = query.data?.totalElements ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  const choose = (value) => {
    setPage(0);
    setParams(value ? { status: value } : {}, { replace: true });
  };

  const retry = async (event) => {
    setBusyId(event.eventId);
    setProblem('');
    try {
      await retryEvent(event.eventId);
      await refreshIntegration();
    } catch (error) {
      setProblem(errorMessage(error));
    } finally {
      setBusyId(null);
    }
  };

  const amount = (event) => <Amount value={event.amount} currency={event.currency} hidden={privacyMode} />;
  const retryButton = (event) => event.status === 'FAILED' && (
    <Button size="sm" onClick={() => retry(event)} disabled={busyId === event.eventId} aria-label={`Retry the ${kindLabel(event.kind).toLowerCase()} from ${formatTime(event.occurredAt)}`}>
      <RotateCw size={14} aria-hidden="true" /> Retry
    </Button>
  );

  return (
    <section aria-label="Event history" className="space-y-4">
      <div role="radiogroup" aria-label="Show" className="flex flex-wrap gap-2">
        {FILTERS.map((filter) => (
          <button
            key={filter.value}
            type="button"
            role="radio"
            aria-checked={status === filter.value}
            onClick={() => choose(filter.value)}
            className={`btn btn-sm ${status === filter.value ? 'btn-gold' : 'btn-glass'}`}
          >
            {filter.label}
          </button>
        ))}
      </div>

      {(problem || query.error) && <p role="alert" className="note note-error">{problem || errorMessage(query.error)}</p>}
      {query.isPending && <div className="space-y-3"><Skeleton className="h-16" /><Skeleton className="h-16" /></div>}

      {query.data && events.length === 0 && (
        <Card><EmptyState title={status ? 'Nothing with that status' : 'No payments sent yet'}>
          {status ? 'Try another filter.' : 'Make a payment, or deposit some play money, and it will appear here as it is sent.'}
        </EmptyState></Card>
      )}

      {events.length > 0 && (
        <>
          <Card className="hidden overflow-x-auto md:block">
            <table className="table">
              <caption className="sr-only">Payments sent to Dueflow, newest first</caption>
              <thead>
                <tr><th scope="col">When</th><th scope="col">Payment</th><th scope="col">Amount</th><th scope="col">Status</th><th scope="col">Detail</th><th scope="col"><span className="sr-only">Action</span></th></tr>
              </thead>
              <tbody>
                {events.map((event) => (
                  <tr key={event.eventId}>
                    <td className="whitespace-nowrap">{formatTime(event.occurredAt)}</td>
                    <td>{kindLabel(event.kind)}</td>
                    <td>{amount(event)}</td>
                    <td><StatusBadge status={event.status} /></td>
                    <td className="max-w-xs text-ivory-2"><Detail event={event} /></td>
                    <td className="text-right">{retryButton(event)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </Card>

          <ul className="space-y-3 md:hidden">
            {events.map((event) => (
              <Card as="li" key={event.eventId} className="space-y-2 p-4">
                <div className="flex items-start justify-between gap-3">
                  <div>
                    <p className="font-medium text-ivory">{kindLabel(event.kind)}</p>
                    <p className="numerals text-xs text-ivory-3">{formatTime(event.occurredAt)}</p>
                  </div>
                  <StatusBadge status={event.status} />
                </div>
                <p className="text-lg text-ivory">{amount(event)}</p>
                <p className="text-sm text-ivory-2"><Detail event={event} /></p>
                {retryButton(event)}
              </Card>
            ))}
          </ul>

          {/* Bottom padding on phones keeps the buttons clear of the assistant button and the bottom bar */}
          <nav aria-label="Pages" className="flex items-center justify-between gap-3 pb-28 lg:pb-0">
            <Button size="sm" onClick={() => setPage((current) => current - 1)} disabled={page === 0}><ChevronLeft size={16} aria-hidden="true" /> Newer</Button>
            <p role="status" className="text-sm text-ivory-2">Page {page + 1} of {pages}</p>
            <Button size="sm" onClick={() => setPage((current) => current + 1)} disabled={page + 1 >= pages}>Older <ChevronRight size={16} aria-hidden="true" /></Button>
          </nav>
        </>
      )}
    </section>
  );
};

export default HistoryScreen;
