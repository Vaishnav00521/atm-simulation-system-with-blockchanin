import { QRCodeSVG } from 'qrcode.react';
import { useParams } from 'react-router-dom';
import { CircleCheck } from 'lucide-react';
import { date, money, t } from '../i18n';
import { Badge, LanguageButton, Loading, Notice, useLoad } from '../ui';

/**
 * What the buyer sees from the link in a reminder; no sign-in. Deliberately calm: no 3D, no
 * flourishes, the display font only in the headline. It must load fast on any phone.
 */
export default function PayPage({ onLanguage }) {
  const { token } = useParams();
  const { data, error } = useLoad(`/api/public/pay/${encodeURIComponent(token)}`);
  if (!data) return <main className="pay"><Loading error={error} /></main>;
  const paid = data.status === 'PAID';
  return (
    <main className="pay">
      <div className="pay-top">
        <span className="muted">Dueflow</span>
        <LanguageButton onLanguage={onLanguage} />
      </div>
      <h1>{t('payTo').replace('{name}', () => data.sellerName)}</h1>
      <section className="card">
        <ul className="list">
          <li><span>{t('buyer')}</span><span>{data.buyerName}</span></li>
          <li><span>{t('number')}</span><span>{data.number}</span></li>
          <li><span>{t('invoiceDate')}</span><span>{date(data.invoiceDate)}</span></li>
          <li><span>{t('due')}</span><span>{date(data.dueDate)}</span></li>
          <li><span>{t('total')}</span><span className="numerals">{money(data.total)}</span></li>
          <li><b>{t('balance')}</b><span><b className="numerals">{money(data.balance)}</b> <Badge status={data.status} /></span></li>
        </ul>
      </section>
      {paid && <p className="card paid-state"><CircleCheck aria-hidden="true" /> {t('paidThanks')}</p>}
      {data.upiLink ? (
        <section className="card">
          <p className="muted">{t('amountDue')}</p>
          <p className="pay-amount numerals">{money(data.balance)}</p>
          <p><a className="button" href={data.upiLink}>{t('payWithUpi')}</a></p>
          <p className="muted">{t('scanToPay')}</p>
          <div className="qr"><QRCodeSVG value={data.upiLink} size={200} marginSize={2} title={t('scanToPay')} /></div>
          <p style={{ marginTop: '1rem' }}>UPI: <b>{data.upiId}</b></p>
          <Notice>{t('checkName')}</Notice>
        </section>
      ) : !paid && data.status !== 'CANCELLED' && <p>{t('noUpi')}</p>}
    </main>
  );
}
