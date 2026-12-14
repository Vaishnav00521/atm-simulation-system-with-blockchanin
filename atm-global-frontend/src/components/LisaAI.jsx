import React, { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { Loader2, Mic, MicOff, Send, Sparkles, X } from 'lucide-react';
import api from '../api/axiosClient';
import { errorMessage } from '../api/errors';
import { languageFor } from '../languages';
import ConfirmPayment from './ConfirmPayment';

const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;

/** The assistant: one floating chat, on every signed-in screen. */
const LisaAI = () => {
  const { t, i18n } = useTranslation();
  const language = languageFor(i18n.language);
  const [open, setOpen] = useState(false);
  const [messages, setMessages] = useState([]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [listening, setListening] = useState(false);
  const [proposal, setProposal] = useState(null);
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
      if (data.proposal) setProposal({ ...data.proposal, id: nextId.current });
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
      <button type="button" onClick={() => setOpen(true)} aria-label={t('assistant.open')} title={t('assistant.open')} className="fixed bottom-6 right-6 w-14 h-14 rounded-full bg-gradient-to-br from-emerald-500 to-teal-600 text-white shadow-lg z-40 flex items-center justify-center">
        <Sparkles size={24} />
      </button>
    );
  }

  return (
    <section aria-label="Lisa" className="fixed bottom-4 right-4 left-4 sm:left-auto sm:w-[400px] h-[600px] max-h-[calc(100vh-2rem)] bg-zinc-950 border border-zinc-800 rounded-3xl shadow-2xl flex flex-col z-50 overflow-hidden">
      <header className="border-b border-zinc-800 p-4 flex justify-between items-center">
        <div>
          <h3 className="text-white font-bold text-lg flex items-center gap-2"><Sparkles size={18} className="text-emerald-400" /> Lisa</h3>
          <p className="text-xs text-zinc-500">{t('assistant.role')}</p>
        </div>
        <button type="button" onClick={() => setOpen(false)} aria-label={t('assistant.close')} className="text-zinc-400 hover:text-white p-2 bg-zinc-900 rounded-xl">
          <X size={18} />
        </button>
      </header>

      <div className="flex-1 overflow-y-auto p-4 space-y-3 custom-scrollbar" aria-live="polite">
        <p className="max-w-[85%] p-3 rounded-2xl text-sm bg-zinc-900 border border-zinc-800 text-zinc-300">{t('assistant.welcome')}</p>
        {messages.length === 0 && (
          <div className="flex flex-wrap gap-2">
            {['askBalance', 'askHistory', 'askWithdraw'].map((key) => (
              <button key={key} type="button" onClick={() => ask(t(`assistant.${key}`))} className="px-3 py-2 bg-zinc-900 border border-zinc-800 rounded-xl text-xs text-zinc-300 hover:border-emerald-500/50">
                {t(`assistant.${key}`)}
              </button>
            ))}
          </div>
        )}
        {messages.map((message) => (
          <p key={message.id} className={`w-fit max-w-[85%] p-3 rounded-2xl text-sm whitespace-pre-wrap break-words ${
            message.from === 'user' ? 'ml-auto bg-emerald-600 text-white'
              : message.from === 'error' ? 'bg-red-500/10 border border-red-500/30 text-red-400'
                : 'bg-zinc-900 border border-zinc-800 text-zinc-300'}`}
          >
            {message.text}
          </p>
        ))}
        {busy && <p className="flex items-center gap-2 text-xs text-emerald-400"><Loader2 size={14} className="animate-spin" /> {t('assistant.thinking')}</p>}
        <div ref={end} />
      </div>

      <form onSubmit={(event) => { event.preventDefault(); ask(input); }} className="p-3 border-t border-zinc-800 flex gap-2">
        <input type="text" value={input} maxLength={1000} onChange={(e) => setInput(e.target.value)} placeholder={t('assistant.placeholder')} aria-label={t('assistant.placeholder')} className="flex-1 min-w-0 bg-zinc-900 border border-zinc-800 text-white text-sm rounded-xl px-4 py-3 focus:outline-none focus:border-emerald-500" />
        {Recognition && (
          <button type="button" onClick={toggleVoice} aria-label={t(listening ? 'assistant.stopVoice' : 'assistant.voice')} className={`p-3 rounded-xl ${listening ? 'text-red-500 bg-red-500/10' : 'text-zinc-400 bg-zinc-900'}`}>
            {listening ? <MicOff size={18} /> : <Mic size={18} />}
          </button>
        )}
        <button type="submit" disabled={!input.trim() || busy} aria-label={t('assistant.send')} className="p-3 rounded-xl bg-emerald-600 text-white disabled:opacity-40">
          <Send size={18} />
        </button>
      </form>
      <p className="px-4 pb-3 text-[11px] leading-snug text-zinc-500">{t('assistant.privacy')}</p>

      {proposal && (
        <ConfirmPayment
          key={proposal.id}
          proposal={proposal}
          onDone={(transaction) => { setProposal(null); add('lisa', t('confirm.done', { reference: transaction.reference })); }}
          onCancel={() => { setProposal(null); add('lisa', t('confirm.cancelled')); }}
        />
      )}
    </section>
  );
};

export default LisaAI;
