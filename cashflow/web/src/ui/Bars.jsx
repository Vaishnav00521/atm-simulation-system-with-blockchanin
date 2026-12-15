import { money } from '../i18n';

/**
 * Bars for one series: each bar's length is its share of the largest, the amount printed at its
 * end. The list itself is the table view: every number is in the text. A row may carry a note.
 */
export const Bars = ({ rows }) => {
  const largest = Math.max(...rows.map(([, amount]) => Number(amount)), 0);
  return (
    <ul className="bars">
      {rows.map(([label, amount, note]) => (
        <li key={label}>
          <span className="bar-label">{label}</span>
          <span className="bar-track" aria-hidden="true">
            <span className="bar-fill" style={{ '--share': `${largest > 0 ? (Number(amount) / largest) * 100 : 0}%` }} />
          </span>
          <span className="bar-value">{money(amount)}</span>
          {note && <small className="bar-note">{note}</small>}
        </li>
      ))}
    </ul>
  );
};
