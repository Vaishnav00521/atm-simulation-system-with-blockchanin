import { TrendingUp } from 'lucide-react';
import { fill, money, shortDate, t } from '../i18n';
import { Reveal, useLoad } from '../ui';
import { Bars } from '../ui/Bars';

/**
 * The next 12 weeks of money coming in. A card of the same bars as the ageing list, with every
 * figure printed, so the list is also the table. It says plainly that this is an estimate.
 */
export default function Forecast({ business }) {
  const { data } = useLoad(`/api/businesses/${business.id}/forecast`);
  // Switched off, or not loaded yet: nothing, rather than an error on the home page
  if (!data) return null;
  const rows = data.weeks.map((week) => [
    `${shortDate(week.start)} – ${shortDate(week.end)}`,
    week.expected,
    Number(week.withoutHistory) > 0 ? fill('forecastNoHistory', { amount: money(week.withoutHistory) }) : null,
  ]);
  const extra = [
    Number(data.later) > 0 && [t('forecastLater'), data.later],
    Number(data.notPlaced) > 0 && [t('forecastOnHold'), data.notPlaced],
  ].filter(Boolean);
  return (
    <Reveal as="section" className="card" aria-label={t('forecastTitle')} data-testid="forecast">
      <div className="card-head">
        <h2>{t('forecastTitle')}</h2>
        <span className="icon-badge" aria-hidden="true"><TrendingUp /></span>
      </div>
      <p className="muted forecast-note">{t('forecastNote')}</p>
      {Number(data.total) === 0 ? <p>{t('forecastNothing')}</p> : (
        <>
          <Bars rows={rows} />
          {extra.length > 0 && (
            <ul className="list amounts forecast-extra">
              {extra.map(([label, amount]) => (
                <li key={label}><span>{label}</span><span className="amount">{money(amount)}</span></li>
              ))}
            </ul>
          )}
        </>
      )}
    </Reveal>
  );
}
