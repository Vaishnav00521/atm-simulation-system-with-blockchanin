import { Fragment, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Check, Download, MessageSquarePlus, Mic, Printer, RotateCcw } from 'lucide-react';
import { useReveal } from '../ui/hooks';
import { parse, questionsOf, slug } from './parse';
import { emptyState, exportRecord, loadState, saveState } from './store';

/** Bold, italics and links inside a line of the Markdown. Links to headings stay on this page. */
export function Inline({ text }) {
  const parts = text.split(/(\*\*[^*]+\*\*|\*[^*]+\*|\[[^\]]+\]\([^)]+\))/g);
  return parts.map((part, i) => {
    if (part.startsWith('**')) return <strong key={i}>{part.slice(2, -2)}</strong>;
    if (/^\*[^*]/.test(part)) return <em key={i}>{part.slice(1, -1)}</em>;
    const link = /^\[([^\]]+)\]\(([^)]+)\)$/.exec(part);
    if (link) return <a key={i} href={link[2].startsWith('#') ? `#${slug(link[2].slice(1))}` : link[2]}>{link[1]}</a>;
    return <Fragment key={i}>{part}</Fragment>;
  });
}

/** A ring that fills with the share of questions asked. */
const Ring = ({ done, total }) => {
  const r = 26;
  const length = 2 * Math.PI * r;
  return (
    <div className="ring" role="img" aria-label={`${done} of ${total} questions asked`}>
      <svg viewBox="0 0 64 64" width="64" height="64" aria-hidden="true">
        <circle cx="32" cy="32" r={r} className="ring-track" />
        <circle cx="32" cy="32" r={r} className="ring-fill" strokeDasharray={length} strokeDashoffset={length * (1 - (total ? done / total : 0))} />
      </svg>
      <span className="ring-text">{done}<small>/{total}</small></span>
    </div>
  );
};

function QuestionCard({ question, asked, note, onAsked, onNote }) {
  const reveal = useReveal();
  const [open, setOpen] = useState(Boolean(note));
  return (
    <article
      ref={reveal}
      id={question.id}
      className={`q-card${asked ? ' asked' : ''}`}
      tabIndex={-1}
      data-question={question.id}
      aria-labelledby={`${question.id}-text`}
    >
      <span className="q-number" aria-hidden="true">{question.n}</span>
      <div className="q-body">
        <p className="q-text" id={`${question.id}-text`}><span className="sr-only">{question.n}. </span><Inline text={question.text} /></p>
        {question.bullets.length > 0 && <ul className="q-bullets">{question.bullets.map((b) => <li key={b}><Inline text={b} /></li>)}</ul>}
        {question.hints.map((hint) => <p key={hint} className="q-hint"><Inline text={hint} /></p>)}
        <div className="q-actions no-print">
          <button type="button" className={asked ? 'asked-toggle on' : 'asked-toggle'} aria-pressed={asked} onClick={onAsked}>
            <Check aria-hidden="true" />Asked
          </button>
          {!open && (
            <button type="button" className="link" onClick={() => setOpen(true)}>
              <MessageSquarePlus aria-hidden="true" />Add notes
            </button>
          )}
        </div>
        {open && (
          <label className="q-notes">
            Notes for question {question.n}
            <textarea rows={3} value={note ?? ''} onChange={(e) => onNote(e.target.value)} autoFocus={!note} />
          </label>
        )}
        {note && <p className="print-only q-note-print">{note}</p>}
      </div>
    </article>
  );
}

function Blocks({ section, state, update }) {
  return section.blocks.map((block, i) => {
    const key = `block-${section.id}-${i}`;
    switch (block.type) {
      case 'group':
        return <h3 key={key} className="q-group">{block.title}{block.time && <span className="time-chip">{block.time}</span>}</h3>;
      case 'question':
        return (
          <QuestionCard
            key={block.id}
            question={block}
            asked={Boolean(state.asked[block.id])}
            note={state.notes[block.id]}
            onAsked={() => update((s) => ({ ...s, asked: { ...s.asked, [block.id]: !s.asked[block.id] } }))}
            onNote={(text) => update((s) => ({ ...s, notes: { ...s.notes, [block.id]: text } }))}
          />
        );
      case 'rule':
        return (
          <div key={key} className="rule-card">
            <span className="rule-number" aria-hidden="true">{block.n}</span>
            <p><span className="sr-only">Rule {block.n}. </span><Inline text={block.text} /></p>
          </div>
        );
      case 'list':
        return <ul key={key} className="chip-list">{block.items.map((text) => <li key={text}><Inline text={text} /></li>)}</ul>;
      case 'table':
        return section.short === 'Record sheet'
          ? <RecordSheet key={key} table={block} state={state} update={update} />
          : (
            <div key={key} className="kv-cards">
              {block.rows.map((row) => (
                <dl key={row[0]} className="kv-card">
                  {block.head.map((label, c) => (
                    <div key={label}><dt>{label}</dt><dd><Inline text={row[c] ?? ''} /></dd></div>
                  ))}
                </dl>
              ))}
            </div>
          );
      default:
        return <p key={key}><Inline text={block.text} /></p>;
    }
  });
}

/** The record sheet as fields to fill in during the interview; the examples are placeholders. */
function RecordSheet({ table, state, update }) {
  return (
    <div className="record">
      {table.rows.map(([field, example]) => (
        <label key={field} className="record-row">
          <span>{field}</span>
          <input
            value={state.record[field] ?? ''} placeholder={example === '…' ? '' : `e.g. ${example}`}
            onChange={(e) => update((s) => ({ ...s, record: { ...s.record, [field]: e.target.value } }))}
          />
        </label>
      ))}
    </div>
  );
}

export default function Interviews({ markdown }) {
  const doc = useMemo(() => parse(markdown), [markdown]);
  const interviews = doc.sections.filter((s) => s.questions);
  const allQuestions = interviews.flatMap(questionsOf);
  const [state, setState] = useState(() => loadState(interviews[0]?.id));
  const [active, setActive] = useState(doc.sections[0]?.id);
  const bar = useRef(null);

  const update = useCallback((change) => setState((current) => {
    const next = change(current);
    saveState(next);
    return next;
  }), []);

  const chosen = interviews.find((s) => s.id === state.kind) ?? interviews[0];
  const shown = state.mode ? [chosen] : doc.sections;
  const counted = state.mode ? questionsOf(chosen) : allQuestions;
  const askedCount = counted.filter((q) => state.asked[q.id]).length;

  // The tab of the section being read, and how far down the page is
  useEffect(() => {
    const watcher = new IntersectionObserver((entries) => {
      entries.forEach((entry) => entry.isIntersecting && setActive(entry.target.id));
    }, { rootMargin: '-30% 0px -60% 0px' });
    document.querySelectorAll('.i-section').forEach((element) => watcher.observe(element));
    const centre = new IntersectionObserver((entries) => {
      entries.forEach((entry) => entry.target.classList.toggle('centre', entry.isIntersecting));
    }, { rootMargin: '-45% 0px -45% 0px' });
    document.querySelectorAll('.q-card').forEach((element) => centre.observe(element));
    const onScroll = () => {
      const max = document.documentElement.scrollHeight - window.innerHeight;
      bar.current?.style.setProperty('--read', String(max > 0 ? window.scrollY / max : 0));
    };
    window.addEventListener('scroll', onScroll, { passive: true });
    onScroll();
    return () => {
      watcher.disconnect();
      centre.disconnect();
      window.removeEventListener('scroll', onScroll);
    };
  }, [state.mode, state.kind]);

  // J and K move between questions; Space marks the focused one as asked
  useEffect(() => {
    const onKey = (event) => {
      if (event.ctrlKey || event.metaKey || event.altKey || /^(INPUT|TEXTAREA|SELECT|BUTTON)$/.test(event.target.tagName)) return;
      const cards = [...document.querySelectorAll('.q-card')];
      const at = cards.indexOf(document.activeElement);
      const key = event.key.toLowerCase();
      if (key === 'j' || key === 'k') {
        event.preventDefault();
        const next = cards[key === 'j' ? Math.min(cards.length - 1, at + 1) : Math.max(0, at - 1)];
        next?.focus({ preventScroll: true });
        next?.scrollIntoView({ block: 'center', behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' });
      } else if (event.key === ' ' && at >= 0) {
        event.preventDefault();
        const id = cards[at].dataset.question;
        update((s) => ({ ...s, asked: { ...s.asked, [id]: !s.asked[id] } }));
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [update]);

  const download = () => {
    const url = URL.createObjectURL(new Blob([exportRecord(doc, state)], { type: 'text/markdown' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = `interview-record-${new Date().toISOString().slice(0, 10)}.md`;
    link.click();
    URL.revokeObjectURL(url);
  };
  const startAgain = () => {
    if (window.confirm('Clear the ticks, notes and record sheet in this browser? Export them first if you need them.')) {
      update((s) => ({ ...emptyState(s.kind), mode: s.mode }));
    }
  };

  return (
    <div className={state.mode ? 'interviews mode' : 'interviews'}>
      <header className="i-header">
        <div>
          <span className="eyebrow">Dueflow · founder's tool · stays in this browser</span>
          <h1>{doc.title}</h1>
          <p className="muted">{allQuestions.length} questions · {interviews.map((s) => `${questionsOf(s).length} ${s.short === s.short.toUpperCase() ? s.short : s.short.toLowerCase()}`).join(', ')}</p>
        </div>
        <Ring done={askedCount} total={counted.length} />
      </header>

      <div className="i-controls no-print">
        <button type="button" className={state.mode ? '' : 'secondary'} aria-pressed={Boolean(state.mode)} onClick={() => update((s) => ({ ...s, mode: !s.mode }))}>
          <Mic aria-hidden="true" />Interview mode
        </button>
        <label className="inline-select">
          Interview
          <select value={chosen.id} onChange={(e) => update((s) => ({ ...s, kind: e.target.value }))}>
            {interviews.map((s) => <option key={s.id} value={s.id}>{s.short}</option>)}
          </select>
        </label>
        <button type="button" className="secondary" onClick={download}><Download aria-hidden="true" />Export record sheet</button>
        <button type="button" className="secondary" onClick={() => window.print()}><Printer aria-hidden="true" />Print</button>
        <button type="button" className="link" onClick={startAgain}><RotateCcw aria-hidden="true" />Start a new interview</button>
        <span className="muted keys">Keys: J next · K previous · Space asked</span>
      </div>

      <nav className="i-tabs no-print" aria-label="Sections">
        <div className="i-tabs-inner">
          {shown.map((s) => (
            <a key={s.id} href={`#${s.id}`} aria-current={active === s.id ? 'true' : undefined}>{s.short}</a>
          ))}
        </div>
        <span className="i-read" ref={bar} aria-hidden="true" />
      </nav>

      <main className="i-main">
        {!state.mode && doc.intro.length > 0 && (
          <section className="i-intro">{doc.intro.map((block, i) => <p key={i}><Inline text={block.text ?? ''} /></p>)}</section>
        )}
        {shown.map((section) => (
          <section key={section.id} id={section.id} className={`i-section${section.questions ? ' questions' : ''}${section.rules ? ' rules' : ''}`}>
            <h2>{section.title}{section.time && <span className="time-chip">{section.time}</span>}</h2>
            <Blocks section={section} state={state} update={update} />
          </section>
        ))}
      </main>
    </div>
  );
}
