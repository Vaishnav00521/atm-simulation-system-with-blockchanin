import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import { date, money, t } from '../i18n';
import { Badge, Errors, useAction } from '../ui';

const count = (key, n) => t(key).replace('{n}', n);
// Problems first: they are what needs the person's attention
const ORDER = { ERROR: 0, NEW: 1, EXISTS: 2 };

export default function Import({ business }) {
  const [file, setFile] = useState(null);
  const [report, setReport] = useState(null);
  const { busy, error, run } = useAction();

  const send = (save) => run(async () => {
    if (file.size > 2 * 1024 * 1024) throw new Error(t('fileTooBig'));
    const body = new FormData();
    body.append('file', file);
    try {
      setReport(await api(`/api/businesses/${business.id}/import?save=${save}`, { method: 'POST', body }));
    } catch (e) {
      // fetch throws TypeError when the chosen file changed on disk or the network failed
      throw e instanceof TypeError ? new Error(t('chooseAgain')) : e;
    }
  });

  return (
    <>
      <h1>{t('importExcel')}</h1>
      <section className="card">
        <p>{t('importHelp')}</p>
        <p><a className="button secondary" href="/api/public/import-template.xlsx" download>{t('template')}</a></p>
        <label>
          {t('excelFile')}
          <input type="file" accept=".xlsx,.xls" onChange={(e) => { setFile(e.target.files[0] ?? null); setReport(null); }} />
        </label>
        <button type="button" disabled={busy || !file} onClick={() => send(false)}>{t('checkFile')}</button>
        <Errors message={error} />
      </section>
      {report && <Report report={report} busy={busy} onSave={() => send(true)} />}
    </>
  );
}

function Report({ report, busy, onSave }) {
  const rows = [...report.rows].sort((a, b) => ORDER[a.status] - ORDER[b.status]);
  return (
    <section className="card" data-testid="report">
      {report.saved
        ? <h2 role="status">{count('imported', report.added)}</h2>
        : <h2>{t('NEW')}: {report.added} · {t('EXISTS')}: {report.existing} · {t('ERROR')}: {report.problems}</h2>}
      {report.outstanding > 0 && <p>{t('newOutstanding')}: <b>{money(report.outstanding)}</b></p>}
      {report.ignoredColumns.length > 0 && <p className="notice">{t('ignoredColumns')} {report.ignoredColumns.join(', ')}</p>}
      {report.problems > 0 && <p className="notice">{t('fixAndRetry')}</p>}
      {!report.saved && (report.added > 0 ? (
        <>
          <p className="muted">{t('checkDates')}</p>
          <button type="button" disabled={busy} onClick={onSave}>{count('importRows', report.added)}</button>
        </>
      ) : <p>{t('nothingNew')}</p>)}
      {report.saved && <p><Link to="/invoices">{t('invoices')}</Link> · <Link to="/buyers">{t('buyers')}</Link></p>}

      <ul className="list amounts">
        {rows.map((r) => (
          <li key={`${r.sheet}-${r.row}`}>
            <span>
              {r.label}
              <br />
              <span className="muted">{t(r.sheet === 'Buyers' ? 'buyers' : 'invoices')}, {t('row')} {r.row}</span>
              {r.invoiceDate && <span className="muted"> · {date(r.invoiceDate)} → {t('due')}: {date(r.dueDate)}</span>}
              {r.message && <><br /><span className={r.status === 'ERROR' ? 'error' : 'muted'}>{r.message}</span></>}
            </span>
            <span style={{ textAlign: 'right' }}>
              {r.balance != null && <>{money(r.balance)}<br /></>}
              <Badge status={r.status} />
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}
