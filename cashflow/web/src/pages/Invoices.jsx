import { useState } from 'react';
import { Link } from 'react-router-dom';
import { FilePlus2, FileSpreadsheet, FileText } from 'lucide-react';
import { date, money, t } from '../i18n';
import { Badge, EmptyState, Loading, PageHeader, useLoad } from '../ui';

const FILTERS = ['all', 'OVERDUE', 'OPEN', 'ON_HOLD', 'PAID'];

export default function Invoices({ business }) {
  const { data, error } = useLoad(`/api/businesses/${business.id}/invoices`);
  const [filter, setFilter] = useState('all');
  if (!data) return <Loading error={error} />;
  const shown = filter === 'all' ? data : data.filter((i) => i.status === filter);
  const count = (status) => (status === 'all' ? data.length : data.filter((i) => i.status === status).length);

  return (
    <>
      <PageHeader title={t('invoices')}>
        <Link className="button fab" to="/invoices/new"><FilePlus2 aria-hidden="true" />{t('newInvoice')}</Link>
        <Link className="button secondary" to="/import"><FileSpreadsheet aria-hidden="true" />{t('importExcel')}</Link>
      </PageHeader>

      {data.length === 0 ? (
        <section className="card"><EmptyState icon={FileText}><p>{t('noInvoices')}</p></EmptyState></section>
      ) : (
        <>
          <div className="chips" role="group" aria-label={t('status')}>
            {FILTERS.filter((f) => f === 'all' || count(f) > 0).map((f) => (
              <button key={f} type="button" className="chip" aria-pressed={filter === f} onClick={() => setFilter(f)}>
                {f === 'all' ? t('all') : t(f)} <span className="count">{count(f)}</span>
              </button>
            ))}
          </div>
          <div className="invoice-table">
            <div className="list-head" aria-hidden="true">
              <span>{t('buyerInvoice')}</span><span>{t('due')}</span><span>{t('balance')}</span><span>{t('status')}</span>
            </div>
            <ul className="invoice-list">
              {shown.map((i) => (
                <li key={i.id}>
                  <Link className={`invoice-row ${i.status}`} to={`/invoices/${i.id}`}>
                    <span className="who">{i.buyerName} · <span className="num">{i.number}</span></span>
                    <span className="meta">{t('due')}: {date(i.dueDate)}</span>
                    <span className="amount">{money(i.balance)}</span>
                    <span className="state"><Badge status={i.status} /></span>
                  </Link>
                </li>
              ))}
            </ul>
          </div>
        </>
      )}
    </>
  );
}
