import React from 'react';
import { useNavigate } from 'react-router-dom';
import { Repeat } from 'lucide-react';
import { useSuggestions } from '../../api/queries';
import { formatAmount } from '../../lib/format';
import { useGlobal } from '../../context/preferences';
import { HIDDEN } from '../ui/Amount';
import Card from '../ui/Card';

const ordinal = (day) => {
  const rest = day % 100;
  if (rest >= 11 && rest <= 13) return `${day}th`;
  return `${day}${{ 1: 'st', 2: 'nd', 3: 'rd' }[day % 10] ?? 'th'}`;
};

/**
 * Transfers made to the same person, for a similar amount, three months running. Only an offer:
 * it opens the schedule form filled in, and the person approves it there as any other.
 */
const RepeatOffers = () => {
  const { privacyMode } = useGlobal();
  const navigate = useNavigate();
  const offers = useSuggestions().data ?? [];
  if (offers.length === 0) return null;

  return (
    <Card as="section" className="space-y-4 p-6" aria-label="Repeating payments">
      <div>
        <h3 className="flex items-center gap-2 font-display text-xl text-ivory"><Repeat size={18} aria-hidden="true" className="text-gold" /> Payments that repeat</h3>
        <p className="mt-1 text-xs text-ivory-3">Nothing is set up until you approve it.</p>
      </div>
      <ul className="space-y-3">
        {offers.map((offer) => (
          <li key={offer.recipient} className="flex flex-col gap-3 rounded-xl border border-line bg-white/[0.02] p-4 sm:flex-row sm:items-center sm:justify-between">
            <p className="min-w-0 break-words text-sm text-ivory-2">
              You sent <span className="font-medium text-ivory">{offer.recipient}</span>{' '}
              <span className="numerals font-medium text-ivory">{privacyMode ? HIDDEN : formatAmount(offer.amount)}</span>{' '}
              around the {ordinal(offer.dayOfMonth)} for {offer.months} months running.
            </p>
            <button
              type="button"
              className="btn btn-glass btn-sm shrink-0"
              onClick={() => navigate('/schedules', {
                state: { prefill: { type: 'TRANSFER', amount: String(offer.amount), targetAddress: offer.recipient, cronExpression: offer.cronExpression } },
              })}
            >
              Make this a schedule<span className="sr-only"> for {offer.recipient}</span>
            </button>
          </li>
        ))}
      </ul>
    </Card>
  );
};

export default RepeatOffers;
