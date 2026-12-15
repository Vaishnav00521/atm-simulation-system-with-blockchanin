/*
 * Ticks, notes and the record sheet of the interview in progress. They are kept only in this
 * browser (localStorage): interviews hold real people's names and figures, and nothing is sent
 * anywhere. Export writes them to a Markdown file to keep with the other interview records.
 */
import { questionsOf } from './parse';

const KEY = 'dueflow.phase0-interview';

export const emptyState = (kind) => ({ kind, mode: false, asked: {}, notes: {}, record: {} });

export function loadState(kind) {
  try {
    const saved = JSON.parse(localStorage.getItem(KEY));
    return saved ? { ...emptyState(kind), ...saved } : emptyState(kind);
  } catch {
    return emptyState(kind);
  }
}

export const saveState = (state) => localStorage.setItem(KEY, JSON.stringify(state));

/** A table cell cannot hold a pipe or a line break. */
const cell = (text) => String(text ?? '').replace(/\|/g, '\\|').replace(/\r?\n/g, '<br>').trim();

/** The record sheet as a Markdown table, then the questions that were asked or have notes. */
export function exportRecord(doc, state) {
  const sheet = doc.sections.find((s) => s.short === 'Record sheet')?.blocks.find((b) => b.type === 'table');
  const lines = ['# Interview record', ''];
  lines.push('| Field | Value |', '| --- | --- |');
  for (const [field] of sheet?.rows ?? []) lines.push(`| ${cell(field)} | ${cell(state.record[field])} |`);

  const sections = doc.sections.filter((s) => s.questions)
    .map((s) => [s, questionsOf(s).filter((q) => state.asked[q.id] || state.notes[q.id]?.trim())])
    .filter(([, questions]) => questions.length > 0);
  if (sections.length > 0) lines.push('', '## Questions');
  for (const [section, questions] of sections) {
    lines.push('', `### ${section.title}`, '');
    for (const q of questions) {
      lines.push(`${q.n}. ${q.text}${state.asked[q.id] ? ' (asked)' : ''}`);
      const note = state.notes[q.id]?.trim();
      if (note) lines.push(...note.split(/\r?\n/).map((line, i) => `   ${i === 0 ? 'Notes: ' : ''}${line}`));
    }
  }
  return `${lines.join('\n')}\n`;
}
