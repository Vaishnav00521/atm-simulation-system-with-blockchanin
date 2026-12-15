/**
 * Turns docs/PHASE_0_INTERVIEWS.md into sections and blocks for the interview page, so the
 * Markdown stays the only copy of the questions. It understands exactly what that file uses:
 * headings, numbered items (with indented continuation lines and sub-bullets), bullets, tables,
 * paragraphs, and inline bold, italics and links.
 */

/** GitHub-style anchor for a heading: "Record sheet" becomes "record-sheet". */
export const slug = (text) => text.toLowerCase().replace(/[*_`]/g, '').replace(/[^\p{L}\p{N}\s-]/gu, '').trim().replace(/\s+/g, '-');

// Short names for the tabs, by what the heading starts with
const SHORT = [
  [/^rules/i, 'Rules'], [/^who/i, 'Who'], [/^supplier/i, 'Supplier'], [/^buyer/i, 'Buyer'],
  [/^questions for the ca/i, 'CA'], [/^questions for the lawyer/i, 'Lawyer'], [/^record sheet/i, 'Record sheet'],
  [/^go or no-go/i, 'Go or no-go'], [/schedule/i, 'Schedule'],
];

/** "Warm-up (5 min)" gives ["Warm-up", "5 min"]. */
const splitTime = (heading) => {
  const match = /^(.*?)\s*\(([^)]*\d[^)]*)\)\s*$/.exec(heading);
  return match ? [match[1], match[2]] : [heading, null];
};

/** Interviewer hints are written as *(…)*; they are taken out of the question's own text. */
const splitHints = (text) => {
  const hints = [];
  const rest = text.replace(/\*\(([^)]*)\)\*/g, (_, hint) => {
    hints.push(hint.trim());
    return '';
  }).replace(/\s{2,}/g, ' ').trim();
  return [rest, hints];
};

const cells = (line) => line.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map((cell) => cell.trim());

export function parse(markdown) {
  const lines = markdown.replace(/\r\n?/g, '\n').split('\n');
  const doc = { title: '', intro: [], sections: [] };
  let section = null;
  let blocks = doc.intro;
  let paragraph = null;
  let item = null; // the numbered item that indented lines continue
  let table = null;

  const close = () => {
    paragraph = null;
    table = null;
  };

  for (const raw of lines) {
    const line = raw.trimEnd();
    if (!line.trim()) {
      close();
      item = null;
      continue;
    }
    let match;
    if ((match = /^# (.+)/.exec(line))) {
      doc.title = match[1].trim();
      continue;
    }
    if ((match = /^## (.+)/.exec(line))) {
      close();
      item = null;
      const [title, time] = splitTime(match[1].trim());
      const short = SHORT.find(([pattern]) => pattern.test(title))?.[1] ?? title;
      // "Supplier interview", "Questions for the CA"; not "Rules for every interview"
      const questions = !/^rules/i.test(title) && /interview$|^questions for/i.test(title);
      section = { id: slug(match[1].trim()), title, short, time, questions, rules: /^rules/i.test(title), blocks: [] };
      doc.sections.push(section);
      blocks = section.blocks;
      continue;
    }
    if ((match = /^### (.+)/.exec(line))) {
      close();
      item = null;
      const [title, time] = splitTime(match[1].trim());
      blocks.push({ type: 'group', title, time });
      continue;
    }
    if (line.trim().startsWith('|')) {
      item = null;
      paragraph = null;
      const row = cells(line);
      if (row.every((cell) => /^:?-{3,}:?$/.test(cell))) continue; // the line under the header
      if (!table) {
        table = { type: 'table', head: row, rows: [] };
        blocks.push(table);
      } else {
        table.rows.push(row);
      }
      continue;
    }
    if ((match = /^(\d+)\.\s+(.*)/.exec(line))) {
      close();
      const isQuestion = section?.questions;
      item = { type: isQuestion ? 'question' : 'rule', n: Number(match[1]), text: match[2], bullets: [], hints: [] };
      if (isQuestion) item.id = `${section.id}-${item.n}`;
      blocks.push(item);
      continue;
    }
    if (item && /^\s+/.test(raw)) {
      const inner = line.trim();
      if (inner.startsWith('- ')) item.bullets.push(inner.slice(2));
      else item.text += ` ${inner}`;
      continue;
    }
    if ((match = /^- (.*)/.exec(line))) {
      item = null;
      paragraph = null;
      const last = blocks[blocks.length - 1];
      if (last?.type === 'list') last.items.push(match[1]);
      else blocks.push({ type: 'list', items: [match[1]] });
      continue;
    }
    item = null;
    if (paragraph) {
      paragraph.text += ` ${line.trim()}`;
    } else {
      paragraph = { type: 'p', text: line.trim() };
      blocks.push(paragraph);
    }
  }

  // Hints come out of the questions' text once each is complete
  for (const each of doc.sections) {
    for (const block of each.blocks) {
      if (block.type === 'question') [block.text, block.hints] = splitHints(block.text);
    }
  }
  return doc;
}

/** The questions of one section, in order. */
export const questionsOf = (section) => section.blocks.filter((block) => block.type === 'question');
