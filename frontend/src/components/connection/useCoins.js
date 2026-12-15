import { useEffect, useRef, useState } from 'react';
import { kindLabel } from './labels';

export const WAIT_AT = 0.55; // how far along a coin that cannot get through stops

/**
 * Turns what the server says about the latest events into coins on the pipe. A payment seen for
 * the first time travels; one that cannot get through stops part of the way; one that went
 * through finishes the trip; one that failed for good drops. Nothing is drawn ahead of the server:
 * a coin finishes its trip only after the event says it was delivered.
 */
export const useCoins = (events, animate) => {
  const [coins, setCoins] = useState([]);
  const [arrivals, setArrivals] = useState(0);
  const [said, setSaid] = useState('');
  const seen = useRef(null);

  useEffect(() => {
    if (!events) return;
    const previous = seen.current;
    seen.current = new Map(events.map((event) => [event.eventId, event.status]));
    if (previous === null) {
      // The first look: what is stuck is shown as stuck; the past is not replayed
      setCoins(animate ? events.filter((event) => event.status === 'RETRYING')
        .map((event) => ({ id: event.eventId, kind: event.kind, phase: 'wait', from: WAIT_AT })) : []);
      return;
    }
    const changed = events.filter((event) => previous.get(event.eventId) !== event.status).reverse();
    if (changed.length === 0) return;
    const words = (event) => {
      if (event.status === 'DELIVERED') return `${kindLabel(event.kind)} arrived in Dueflow.`;
      if (event.status === 'RETRYING') return `${kindLabel(event.kind)} is waiting: Dueflow is not answering. It will be tried again.`;
      return `${kindLabel(event.kind)} could not be delivered. Open the history and choose Retry.`;
    };
    setSaid(changed.map(words).join(' '));
    if (!animate) return;
    setCoins((current) => {
      const kept = current.filter((coin) => !changed.some((event) => event.eventId === coin.id));
      const next = changed.map((event) => {
        const resting = current.find((coin) => coin.id === event.eventId && coin.phase === 'wait');
        return {
          id: event.eventId,
          kind: event.kind,
          phase: event.status === 'DELIVERED' ? 'arrive' : event.status === 'RETRYING' ? 'wait' : 'dead',
          from: resting ? WAIT_AT : 0,
        };
      });
      return [...kept, ...next];
    });
  }, [events, animate]);

  const finish = (id, phase) => {
    setCoins((current) => current.filter((coin) => !(coin.id === id && coin.phase === phase)));
    if (phase === 'arrive') setArrivals((count) => count + 1);
  };

  return { coins, arrivals, said, finish };
};
