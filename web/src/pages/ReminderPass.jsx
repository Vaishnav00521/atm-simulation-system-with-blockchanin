import { useState } from 'react';
import { BellRing, MessageCircle, MessageSquareText } from 'lucide-react';
import { api } from '../api';
import { fill, money, t } from '../i18n';
import { Errors, useAction } from '../ui';

/**
 * Today's reminders one after another: each is prepared in turn, shown with the button that opens
 * WhatsApp or the messages app, and the next follows once "I sent it" is pressed. It is faster,
 * not automatic: a browser blocks windows opened by a script, and the message must leave the
 * person's own phone, so every one still needs a tap.
 */
export default function ReminderPass({ business, reminders, onDone }) {
  const [started, setStarted] = useState(false);
  const [channel, setChannel] = useState('WHATSAPP');
  const [index, setIndex] = useState(0);
  const [prepared, setPrepared] = useState(null);
  const [problem, setProblem] = useState(null);
  const [counts, setCounts] = useState({ sent: 0, left: 0 });
  const [finished, setFinished] = useState(false);
  // The list as it was when the pass began: marking one sent must not move the others under it
  const [queue, setQueue] = useState([]);
  const { busy, error, run } = useAction();

  const prepare = (position, how, list = queue) => run(async () => {
    setPrepared(null);
    setProblem(null);
    const reminder = list[position];
    try {
      setPrepared(await api(`/api/businesses/${business.id}/invoices/${reminder.id}/reminders`,
        { method: 'POST', body: { channel: how } }));
    } catch (e) {
      // For example a buyer with no mobile number: say so, and let the person go on
      setProblem(e.message);
    }
  });

  const finish = (sent, left) => {
    setCounts({ sent, left });
    setFinished(true);
    setPrepared(null);
    onDone();
  };

  const start = () => {
    setQueue(reminders);
    setStarted(true);
    setFinished(false);
    setIndex(0);
    setCounts({ sent: 0, left: 0 });
    prepare(0, channel, reminders);
  };

  const next = (sentNow) => {
    const sent = counts.sent + (sentNow ? 1 : 0);
    const left = counts.left + (sentNow ? 0 : 1);
    if (index + 1 >= queue.length) {
      finish(sent, left);
      return;
    }
    setCounts({ sent, left });
    setIndex(index + 1);
    prepare(index + 1, channel);
  };

  const markSent = () => run(async () => {
    await api(`/api/businesses/${business.id}/reminders/${prepared.id}/sent`, { method: 'POST' });
    next(true);
  });

  const stop = () => {
    // What was marked sent stays sent; what was not stays due
    finish(counts.sent, queue.length - counts.sent);
  };

  const pick = (how) => {
    setChannel(how);
    prepare(index, how);
  };

  if (!started) {
    return (
      <div className="pass-start">
        <button type="button" onClick={start}><BellRing aria-hidden="true" />{t('passStart')}</button>
      </div>
    );
  }
  if (finished) {
    return (
      <div className="pass step-in" role="status">
        <p><b>{fill('passDone', counts)}</b></p>
        <button type="button" className="secondary" onClick={() => setStarted(false)}>{t('close')}</button>
      </div>
    );
  }

  const reminder = queue[index];
  return (
    <div className="pass step-in" aria-label={t('passStart')} role="group">
      <div className="pass-head">
        <b>{fill('passStep', { i: index + 1, n: queue.length })}</b>
        <span>{reminder.buyerName} · {reminder.number} · {money(reminder.balance)}</span>
      </div>
      <div className="row" role="group" aria-label={t('passSendBy')}>
        <span className="muted">{t('passSendBy')}</span>
        <button type="button" className={channel === 'WHATSAPP' ? '' : 'secondary'} aria-pressed={channel === 'WHATSAPP'}
          disabled={busy} onClick={() => pick('WHATSAPP')}><MessageCircle aria-hidden="true" />WhatsApp</button>
        <button type="button" className={channel === 'SMS' ? '' : 'secondary'} aria-pressed={channel === 'SMS'}
          disabled={busy} onClick={() => pick('SMS')}><MessageSquareText aria-hidden="true" />SMS</button>
      </div>
      {prepared && <pre className="message" data-testid="pass-message">{prepared.body}</pre>}
      <Errors message={problem || error} />
      <div className="row end">
        {prepared && (
          <>
            {/* A link the person taps, because browsers block windows opened after a wait */}
            <a className="button" href={prepared.link} target="_blank" rel="noreferrer">
              {channel === 'WHATSAPP' ? t('openWhatsApp') : t('openSms')}
            </a>
            <button type="button" className="secondary" disabled={busy} onClick={markSent}>{t('iSentIt')}</button>
          </>
        )}
        <button type="button" className="secondary" disabled={busy} onClick={() => next(false)}>{t('passSkip')}</button>
        <button type="button" className="link" disabled={busy} onClick={stop}>{t('passStop')}</button>
      </div>
      <p className="muted pass-note">{t('passTap')}</p>
    </div>
  );
}
