import { Link } from 'react-router-dom';
import { AlarmClock, BellRing, CalendarCheck, CalendarClock, FilePlus2, Hourglass, IndianRupee, UserPlus, Users } from 'lucide-react';
import { date, money, t } from '../i18n';
import { Bars, EmptyState, Loading, PageHeader, Reveal, RollingAmount, Tilt, initials, useLoad } from '../ui';
import Forecast from './Forecast';
import ReminderPass from './ReminderPass';

/** The next invoices to fall due, soonest first: at most five, and nothing when there are none. */
function NextDue({ business }) {
  const { data } = useLoad(`/api/businesses/${business.id}/invoices`);
  const next = (data ?? [])
    .filter((i) => i.status === 'OPEN' && i.dueDate)
    .sort((a, b) => a.dueDate.localeCompare(b.dueDate))
    .slice(0, 5);
  if (next.length === 0) return null;
  return (
    <Reveal as="section" className="card">
      <div className="card-head">
        <h2>{t('nextDue')}</h2>
        <span className="icon-badge" aria-hidden="true"><CalendarCheck /></span>
      </div>
      <ul className="list amounts">
        {next.map((i) => (
          <li key={i.id}>
            <span>
              <Link to={`/invoices/${i.id}`}>{i.buyerName} · {i.number}</Link>
              <br /><span className="muted">{t('due')}: {date(i.dueDate)}</span>
            </span>
            <span className="amount">{money(i.balance)}</span>
          </li>
        ))}
      </ul>
    </Reveal>
  );
}

export default function Home({ business }) {
  const { data, error, reload } = useLoad(`/api/businesses/${business.id}/dashboard`);
  if (!data) return <Loading error={error} rows={4} />;
  const overdue = Number(data.overdue) > 0;
  return (
    <>
      <PageHeader eyebrow={business.legalName} title={t('overview')}>
        <Link className="button" to="/invoices/new"><FilePlus2 aria-hidden="true" />{t('newInvoice')}</Link>
        <Link className="button secondary" to="/buyers"><UserPlus aria-hidden="true" />{t('addBuyer')}</Link>
      </PageHeader>

      <div className="stats">
        <Tilt className="stat lead-stat">
          <span className="stat-icon" aria-hidden="true"><IndianRupee /></span>
          {t('owed')}<RollingAmount value={data.owed} data-testid="owed" />
        </Tilt>
        <Tilt className={`stat${overdue ? ' alert' : ''}`}>
          <span className="stat-icon" aria-hidden="true"><AlarmClock /></span>
          {t('overdue')}<RollingAmount value={data.overdue} data-testid="overdue" />
        </Tilt>
        <Tilt className="stat">
          <span className="stat-icon" aria-hidden="true"><CalendarClock /></span>
          {t('dueWeek')}<RollingAmount value={data.dueWithin7Days} />
        </Tilt>
      </div>

      <Reveal as="section" className="card">
        <div className="card-head">
          <h2>{t('remindToday')}</h2>
          <span className="icon-badge" aria-hidden="true"><BellRing /></span>
        </div>
        {data.reminders.length === 0 ? <EmptyState icon={BellRing}><p>{t('nothingToSend')}</p></EmptyState> : (
          <>
          {data.features?.reminderPass && <ReminderPass business={business} reminders={data.reminders} onDone={reload} />}
          <ul className="list amounts">
            {data.reminders.map((r) => (
              <li key={r.id}>
                <span className="reminder-row">
                  <span className="avatar" aria-hidden="true">{initials(r.buyerName)}</span>
                  <Link to={`/invoices/${r.id}`}>{r.buyerName} · {r.number}</Link>
                </span>
                <span>
                  <span className="amount">{money(r.balance)}</span>
                  {r.daysOverdue > 0 && <><br /><span className="muted">{r.daysOverdue} {t('daysLate')}</span></>}
                </span>
              </li>
            ))}
          </ul>
          </>
        )}
      </Reveal>

      <NextDue business={business} />
      {data.features?.forecast && <Forecast business={business} />}

      <div className="grid-2">
        <Reveal as="section" className="card" delay={2}>
          <div className="card-head">
            <h2>{t('ageing')}</h2>
            <span className="icon-badge" aria-hidden="true"><Hourglass /></span>
          </div>
          <Bars rows={Object.entries(data.ageing).map(([bucket, amount]) => [t(bucket), amount])} />
        </Reveal>

        {data.topBuyers.length > 0 && (
          <Reveal as="section" className="card" delay={4}>
            <div className="card-head">
              <h2>{t('topBuyers')}</h2>
              <span className="icon-badge" aria-hidden="true"><Users /></span>
            </div>
            <Bars rows={data.topBuyers.map((b) => [b.buyerName, b.balance])} />
          </Reveal>
        )}
      </div>
    </>
  );
}
