import { useState } from 'react';
import { Link } from 'react-router-dom';
import { Download, FileSpreadsheet, ScanSearch } from 'lucide-react';
import { api } from '../api';
import { date, money, t } from '../i18n';
import { Badge, Errors, Notice, PageHeader, useAction } from '../ui';

const count = (key, n) => t(key).replace('{n}', n);
// Problems first: they are what needs the person's attention
const ORDER = { ERROR: 0, NEW: 1, EXISTS: 2 };

export default function Import({ business }) {
  const [file, setFile] = useState(null);
  const [report, setReport] = useState(null);
  const [over, setOver] = useState(false);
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
      <PageHeader eyebrow={t('invoices')} title={t('importExcel')} />
      <section className="card">
        <p>{t('importHelp')}</p>
        <p><a className="button secondary" href="/api/public/import-template.xlsx" download><Download aria-hidden="true" />{t('template')}</a></p>

        {/* The file input covers the whole zone, so a click or a dropped file lands on it */}
        <div
          className={`dropzone${over ? ' over' : ''}`}
          onDragEnter={() => setOver(true)}
          onDragLeave={(e) => !e.currentTarget.contains(e.relatedTarget) && setOver(false)}
          onDrop={() => setOver(false)}
        >
          <span className="dz-icon" aria-hidden="true"><FileSpreadsheet /></span>
          <label htmlFor="excel-file" className="dz-title">{t('excelFile')}</label>
          <span id="excel-hint" className="muted">{t('dropHere')} · {t('dropHint')}</span>
          {file && <span className="dz-file">{file.name}</span>}
          <input
            id="excel-file" type="file" accept=".xlsx,.xls" aria-describedby="excel-hint"
            onChange={(e) => { setFile(e.target.files[0] ?? null); setReport(null); }}
          />
        </div>

        <button type="button" disabled={busy || !file} onClick={() => send(false)}><ScanSearch aria-hidden="true" />{t('checkFile')}</button>
        {busy && <div className="progress busy" role="progressbar" aria-label={t('checking')} style={{ marginTop: '1rem' }}><span /></div>}
        <Errors message={error} />
      </section>
      {report && <Report report={report} busy={busy} onSave={() => send(true)} />}
    </>
  );
}

function Report({ report, busy, onSave }) {
  const rows = [...report.rows].sort((a, b) => ORDER[a.status] - ORDER[b.status]);
  return (
    <section className="card step-in" data-testid="report">
      {report.saved
        ? <h2 role="status">{count('imported', report.added)}</h2>
        : <h2>{t('NEW')}: {report.added} · {t('EXISTS')}: {report.existing} · {t('ERROR')}: {report.problems}</h2>}
      {report.outstanding > 0 && <p>{t('newOutstanding')}: <b className="numerals">{money(report.outstanding)}</b></p>}
      {report.ignoredColumns.length > 0 && <Notice>{t('ignoredColumns')} {report.ignoredColumns.join(', ')}</Notice>}
      {report.problems > 0 && <Notice>{t('fixAndRetry')}</Notice>}
      {!report.saved && (report.added > 0 ? (
        <>
          <p className="muted">{t('checkDates')}</p>
          <p><button type="button" disabled={busy} onClick={onSave}>{count('importRows', report.added)}</button></p>
        </>
      ) : <p>{t('nothingNew')}</p>)}
      {report.saved && <p><Link to="/invoices">{t('invoices')}</Link> · <Link to="/buyers">{t('buyers')}</Link></p>}

      <div className="report-table">
        <table>
          <thead>
            <tr><th>{t('item')}</th><th>{t('description')}</th><th>{t('invoiceDate')} → {t('due')}</th><th className="num">{t('balance')}</th><th>{t('status')}</th></tr>
          </thead>
          <tbody>
            {rows.map((r) => (
              <tr key={`${r.sheet}-${r.row}`} className={r.status}>
                <td className="muted" data-label={t('item')}>{t(r.sheet === 'Buyers' ? 'buyers' : 'invoices')}, {t('row')} {r.row}</td>
                <td data-label={t('description')}>
                  {r.label}
                  {r.message && <><br /><span className={r.status === 'ERROR' ? 'error' : 'muted'}>{r.message}</span></>}
                </td>
                <td data-label={`${t('invoiceDate')} → ${t('due')}`}>{r.invoiceDate && <>{date(r.invoiceDate)} → {t('due')}: {date(r.dueDate)}</>}</td>
                <td className="num" data-label={t('balance')}>{r.balance != null && money(r.balance)}</td>
                <td data-label={t('status')}><Badge status={r.status} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}
