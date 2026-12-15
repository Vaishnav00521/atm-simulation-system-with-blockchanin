// The Flow as a still picture, in CSS and SVG: what phones without 3D, and people who turned
// motion off, see. Made-up amounts, like the live scene.
const SHEETS = [
  { left: '54%', top: '16%', r: '-8deg', d: '0s', amount: '₹18,400', due: 'Due 14 Jan' },
  { left: '65%', top: '24%', r: '5deg', d: '-2s', amount: '₹42,000', due: 'Due 3 Feb' },
  { left: '75%', top: '14%', r: '-4deg', d: '-4s', amount: '₹9,960', due: 'Due 28 Feb' },
];

const FlowPoster = () => (
  <div className="flow-poster">
    <svg className="ribbon" viewBox="0 0 1000 600" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
      <defs>
        <linearGradient id="flow-ribbon" x1="0" x2="1">
          <stop offset="0" stopColor="#cfe3d8" stopOpacity="0" />
          <stop offset="0.35" stopColor="#cfe3d8" stopOpacity="0.85" />
          <stop offset="1" stopColor="#b9d8c8" stopOpacity="0.95" />
        </linearGradient>
      </defs>
      <path d="M 260 70 C 420 10, 520 230, 640 200 S 820 60, 880 200 S 870 380, 812 445" fill="none" stroke="#b08a3e" strokeOpacity="0.35" strokeWidth="62" strokeLinecap="round" />
      <path d="M 260 70 C 420 10, 520 230, 640 200 S 820 60, 880 200 S 870 380, 812 445" fill="none" stroke="url(#flow-ribbon)" strokeWidth="56" strokeLinecap="round" />
    </svg>
    {SHEETS.map((sheet) => (
      <div key={sheet.amount} className="sheet-mini" style={{ left: sheet.left, top: sheet.top, '--r': sheet.r, '--d': sheet.d }}>
        INVOICE
        <i /><i /><i />
        <b>{sheet.amount}</b>
        <span className="due">{sheet.due}</span>
      </div>
    ))}
    <span className="shadow" style={{ left: 'calc(79% - 70px)', bottom: '14%' }} />
    <div className="coins" style={{ left: 'calc(79% - 43px)', bottom: 'calc(14% + 10px)' }}>
      {Array.from({ length: 7 }, (_, i) => <span key={i} className="coin" />)}
    </div>
  </div>
);

export default FlowPoster;
