import { QRCodeSVG } from 'qrcode.react';
import { useParams } from 'react-router-dom';
import { date, getLanguage, money, t } from '../i18n';
import { Badge, Loading, useLoad } from '../ui';

/** What the buyer sees from the link in a reminder; no sign-in. */
export default function PayPage({ onLanguage }) {
  const { token } = useParams();
  const { data, error } = useLoad(`/api/public/pay/${encodeURIComponent(token)}`);
  if (!data) return <main><Loading error={error} /></main>;
  return (
    <main>
      <p><button type="button" className="link" onClick={() => onLanguage(getLanguage() === 'en' ? 'hi' : 'en')}>{getLanguage() === 'en' ? 'हिन्दी' : 'English'}</button></p>
      <h1>{t('payTo').replace('{name}', () => data.sellerName)}</h1>
      <section className="card">
        <ul className="list">
          <li><span>{t('buyer')}</span><span>{data.buyerName}</span></li>
          <li><span>{t('number')}</span><span>{data.number}</span></li>
          <li><span>{t('invoiceDate')}</span><span>{date(data.invoiceDate)}</span></li>
          <li><span>{t('due')}</span><span>{date(data.dueDate)}</span></li>
          <li><span>{t('total')}</span><span>{money(data.total)}</span></li>
          <li><b>{t('balance')}</b><span><b>{money(data.balance)}</b> <Badge status={data.status} /></span></li>
        </ul>
      </section>
      {data.upiLink ? (
        <section className="card">
          <p><a className="button" href={data.upiLink}>{t('payWithUpi')}</a></p>
          <p className="muted">{t('scanToPay')}</p>
          <QRCodeSVG value={data.upiLink} size={200} marginSize={2} />
          <p>UPI: <b>{data.upiId}</b></p>
          <p className="notice">{t('checkName')}</p>
        </section>
      ) : data.status !== 'PAID' && data.status !== 'CANCELLED' && <p>{t('noUpi')}</p>}
    </main>
  );
}
