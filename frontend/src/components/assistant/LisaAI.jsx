import React, { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { motion } from 'framer-motion';
import { Lock, Mic, MicOff, Send, Sparkles, X } from 'lucide-react';
import api from '../../api/axiosClient';
import { errorMessage } from '../../api/errors';
import { languageFor } from '../../i18n/languages';
import { useMotionAllowed } from '../../design/motion';

const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;

/** The assistant: one floating chat, on every signed-in screen. */
const LisaAI = () => {
  const { t, i18n } = useTranslation();
  const allowed = useMotionAllowed();
  const language = languageFor(i18n.language);
  const [open, setOpen] = useState(false);
  const [messages, setMessages] = useState([]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [listening, setListening] = useState(false);
  const recognition = useRef(null);
  const end = useRef(null);
  const nextId = useRef(0);

  const add = (from, text) => {
    nextId.current += 1;
    const message = { id: nextId.current, from, text };
    setMessages((previous) => [...previous, message]);
  };

  useEffect(() => {
    end.current?.scrollIntoView({ block: 'end' });
  }, [messages, busy, open]);

  useEffect(() => () => recognition.current?.abort(), []);

  const ask = async (text) => {
    if (!text.trim() || busy) return;
    add('user', text.trim());
    setInput('');
    setBusy(true);
    try {
      // Never cached: balances change
      const { data } = await api.post('/api/ai/chat', { message: text.trim(), language: language.code });
      add('lisa', data.reply);
    } catch (error) {
      add('error', errorMessage(error));
    } finally {
      setBusy(false);
    }
  };

  const toggleVoice = () => {
    if (listening) {
      recognition.current?.abort();
      return;
    }
    const listener = new Recognition();
    listener.lang = language.speech;
    // Only fills the box: what was heard is read and sent by the user
    listener.onresult = (event) => setInput(event.results[0][0].transcript);
    listener.onend = () => setListening(false);
    listener.onerror = () => setListening(false);
    recognition.current = listener;
    listener.start();
    setListening(true);
  };

  if (!open) {
    return (
      <button
        type="button"
        onClick={() => setOpen(true)}
        aria-label={t('assistant.open')}
        title={t('assistant.open')}
        className="fixed bottom-24 right-4 z-40 grid h-14 w-14 place-items-center rounded-full border border-gold-light/40 bg-[radial-gradient(circle_at_30%_25%,#f2e1b0,#d8b76e_45%,#8a6a2c)] text-gold-ink shadow-e3 transition-transform duration-quick hover:scale-105 motion-safe:animate-[breathe_4s_ease-in-out_infinite] lg:bottom-6 lg:right-6"
      >
        <Sparkles size={24} aria-hidden="true" />
      </button>
    );
  }

  const bubble = {
    user: 'ml-auto rounded-br-md bg-gradient-to-br from-gold to-gold-deep text-gold-ink',
    error: 'rounded-bl-md border border-garnet/30 bg-garnet/10 text-[#ffb4b7]',
    lisa: 'rounded-bl-md border border-line bg-white/[0.04] text-ivory',
  };

  return (
    <motion.section
      aria-label="Lisa"
      initial={allowed ? { opacity: 0, y: 24, scale: 0.97 } : { opacity: 0 }}
      animate={{ opacity: 1, y: 0, scale: 1 }}
      transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
      style={{ transformOrigin: 'bottom right' }}
      className="glass glass-edge fixed bottom-4 left-4 right-4 z-50 flex h-[600px] max-h-[calc(100vh-2rem)] flex-col overflow-hidden rounded-dialog sm:left-auto sm:w-[400px]"
    >
      <header className="flex items-center justify-between border-b border-line p-4">
        <div className="flex items-center gap-3">
          <span aria-hidden="true" className="grid h-10 w-10 place-items-center rounded-full bg-[radial-gradient(circle_at_30%_25%,#f2e1b0,#d8b76e_45%,#8a6a2c)] text-gold-ink"><Sparkles size={18} /></span>
          <div>
            <h3 className="font-display text-lg text-ivory">Lisa</h3>
            <p className="text-xs text-ivory-3">{t('assistant.role')}</p>
          </div>
        </div>
        <button type="button" onClick={() => setOpen(false)} aria-label={t('assistant.close')} className="btn btn-ghost btn-icon btn-sm">
          <X size={18} aria-hidden="true" />
        </button>
      </header>

      <div className="custom-scrollbar flex-1 space-y-3 overflow-y-auto p-4" aria-live="polite">
        <p className={`max-w-[85%] rounded-2xl p-3 text-sm ${bubble.lisa}`}>{t('assistant.welcome')}</p>
        <p className="flex items-center gap-1.5 text-[11px] text-ivory-3"><Lock size={12} aria-hidden="true" /> {t('assistant.readOnly')}</p>
        {messages.length === 0 && (
          <div className="flex flex-wrap gap-2">
            {['askBalance', 'askHistory', 'askLimit', 'askMonth'].map((key) => (
              <button key={key} type="button" onClick={() => ask(t(`assistant.${key}`))} className="btn btn-glass btn-sm rounded-full">
                {t(`assistant.${key}`)}
              </button>
            ))}
          </div>
        )}
        {messages.map((message) => (
          <motion.p
            key={message.id}
            initial={allowed ? { opacity: 0, y: 8 } : { opacity: 0 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
            className={`w-fit max-w-[85%] whitespace-pre-wrap break-words rounded-2xl p-3 text-sm ${bubble[message.from] ?? bubble.lisa}`}
          >
            {message.text}
          </motion.p>
        ))}
        {busy && (
          <p className="flex w-fit items-center gap-2 rounded-2xl rounded-bl-md border border-line bg-white/[0.04] px-3 py-2.5 text-xs text-ivory-2">
            <span aria-hidden="true" className="flex gap-1">
              {[0, 1, 2].map((dot) => <span key={dot} className="h-1.5 w-1.5 rounded-full bg-gold motion-safe:animate-bounce" style={{ animationDelay: `${dot * 120}ms` }} />)}
            </span>
            {t('assistant.thinking')}
          </p>
        )}
        <div ref={end} />
      </div>

      <form onSubmit={(event) => { event.preventDefault(); ask(input); }} className="flex gap-2 border-t border-line p-3">
        <input type="text" value={input} maxLength={1000} onChange={(e) => setInput(e.target.value)} placeholder={t('assistant.placeholder')} aria-label={t('assistant.placeholder')} className="field min-w-0 flex-1 rounded-full" />
        {Recognition && (
          <button type="button" onClick={toggleVoice} aria-label={t(listening ? 'assistant.stopVoice' : 'assistant.voice')} className={`btn btn-icon rounded-full ${listening ? 'btn-danger' : 'btn-glass'}`}>
            {listening ? <MicOff size={18} aria-hidden="true" /> : <Mic size={18} aria-hidden="true" />}
          </button>
        )}
        <button type="submit" disabled={!input.trim() || busy} aria-label={t('assistant.send')} className="btn btn-gold btn-icon rounded-full">
          <Send size={18} aria-hidden="true" />
        </button>
      </form>
      <p className="px-4 pb-3 text-[11px] leading-snug text-ivory-3">{t('assistant.privacy')}</p>
    </motion.section>
  );
};

export default LisaAI;
