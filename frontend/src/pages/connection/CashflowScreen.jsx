import { useState } from 'react';
import { useOutletContext } from 'react-router-dom';
import { EyeOff, Table2 } from 'lucide-react';
import { useSeries } from '../../api/integration';
import { errorMessage } from '../../api/errors';
import { useGlobal } from '../../context/preferences';
import SeriesChart, { IN_COLOUR, OUT_COLOUR } from '../../components/connection/SeriesChart';
import Amount from '../../components/ui/Amount';
import Button from '../../components/ui/Button';
import Card from '../../components/ui/Card';
import EmptyState from '../../components/ui/EmptyState';
import Skeleton from '../../components/ui/Skeleton';

const RANGES = [{ days: 7, label: '7 days' }, { days: 30, label: '30 days' }, { days: 90, label: '90 days' }];
const BUCKETS = [{ value: 'DAY', label: 'Day' }, { value: 'WEEK', label: 'Week' }, { value: 'MONTH', label: 'Month' }];

/** A day in India, which is how Dueflow counts days, as YYYY-MM-DD. */
const indiaDay = (offsetDays = 0) => new Date(Date.now() + 5.5 * 3600_000 - offsetDays * 86_400_000).toISOString().slice(0, 10);

const Segmented = ({ label, options, value, onChange, name }) => (
  <div role="radiogroup" aria-label={label} className="flex gap-1 rounded-full border border-line bg-white/[0.03] p-1">
    {options.map((option) => (
      <button
        key={option[name]}
        type="button"
        role="radio"
        aria-checked={value === option[name]}
        onClick={() => onChange(option[name])}
        className={`min-h-[36px] rounded-full px-3.5 text-sm font-medium transition-colors duration-quick ${value === option[name] ? 'bg-gold text-gold-ink' : 'text-ivory-2 hover:text-ivory'}`}
      >
        {option.label}
      </button>
    ))}
  </div>
);

const Total = ({ label, value, currency, hidden, colour }) => (
  <div className="rounded-card border border-line bg-white/[0.02] p-4">
    <p className="flex items-center gap-2 text-sm text-ivory-2">
      {colour && <span aria-hidden="true" className="h-2.5 w-2.5 rounded-sm" style={{ background: colour }} />} {label}
    </p>
    <Amount value={value} currency={currency} hidden={hidden} className="mt-1 block font-display text-2xl text-ivory" />
  </div>
);

/** Screen 4: what Dueflow holds for this link, as the money in and out of the account. */
const CashflowScreen = () => {
  const { link } = useOutletContext();
  const { privacyMode } = useGlobal();
  const [days, setDays] = useState(30);
  const [bucket, setBucket] = useState('DAY');
  const [asTable, setAsTable] = useState(false);
  const from = indiaDay(days - 1);
  const to = indiaDay(0);
  const query = useSeries({ linkId: link.linkId, from, to, bucket });
  const data = query.data;
  const currency = data?.currency ?? 'INR';
  const empty = data && data.points.every((p) => Number(p.moneyIn) === 0 && Number(p.moneyOut) === 0);

  return (
    <section aria-label="Cashflow" className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Segmented label="Period" name="days" options={RANGES} value={days} onChange={setDays} />
        <Segmented label="Group by" name="value" options={BUCKETS} value={bucket} onChange={setBucket} />
      </div>

      {query.isPending && <div className="space-y-3"><Skeleton className="h-24" /><Skeleton className="h-72" /></div>}

      {query.isError && (
        <div className="space-y-3">
          <p role="alert" className="note note-error">
            Dueflow did not answer: {errorMessage(query.error)} What you see on the other screens is not affected.
          </p>
          <Button onClick={() => query.refetch()}>Try again</Button>
        </div>
      )}

      {data && (
        <>
          <div className="grid gap-3 sm:grid-cols-3">
            <Total label="Money in" value={data.totals.moneyIn} currency={currency} hidden={privacyMode} colour={IN_COLOUR} />
            <Total label="Money out" value={data.totals.moneyOut} currency={currency} hidden={privacyMode} colour={OUT_COLOUR} />
            <Total label="Net" value={data.totals.net} currency={currency} hidden={privacyMode} />
          </div>

          <Card className="space-y-4 p-4 sm:p-6">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <ul className="flex gap-4 text-sm text-ivory-2" aria-label="Legend">
                <li className="flex items-center gap-2"><span aria-hidden="true" className="h-2.5 w-2.5 rounded-sm" style={{ background: IN_COLOUR }} /> Money in</li>
                <li className="flex items-center gap-2"><span aria-hidden="true" className="h-2.5 w-2.5 rounded-sm" style={{ background: OUT_COLOUR }} /> Money out</li>
              </ul>
              <Button size="sm" aria-pressed={asTable} onClick={() => setAsTable((value) => !value)} disabled={privacyMode}>
                <Table2 size={14} aria-hidden="true" /> {asTable ? 'Show chart' : 'Show table'}
              </Button>
            </div>

            {privacyMode ? (
              <EmptyState icon={EyeOff} title="Amounts are hidden">Turn off the privacy shield (the eye at the top) to see the chart.</EmptyState>
            ) : empty ? (
              <EmptyState title="Nothing in this period">Payments you make while linked show up here once Dueflow has them.</EmptyState>
            ) : asTable ? (
              <div className="overflow-x-auto">
                <table className="table">
                  <caption className="sr-only">Money in and out by {bucket.toLowerCase()}</caption>
                  <thead><tr><th scope="col">From</th><th scope="col">In</th><th scope="col">Out</th><th scope="col">Net</th></tr></thead>
                  <tbody>
                    {data.points.map((point) => (
                      <tr key={point.start}>
                        <th scope="row" className="font-normal">{point.start}</th>
                        <td><Amount value={point.moneyIn} currency={currency} /></td>
                        <td><Amount value={point.moneyOut} currency={currency} /></td>
                        <td><Amount value={point.net} currency={currency} /></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            ) : (
              <SeriesChart points={data.points} currency={currency} bucket={bucket} />
            )}
          </Card>
          <p className="text-xs text-ivory-3">Days are counted in India time, as Dueflow counts them. The figures are what Dueflow holds, not a second calculation.</p>
        </>
      )}
    </section>
  );
};

export default CashflowScreen;
