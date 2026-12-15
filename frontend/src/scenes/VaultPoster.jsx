/**
 * The Vault without WebGL: the same composition in layered gradients, CSS 3D and SVG.
 * Shown before the scene loads, and instead of it when 3D is not allowed.
 */
const DUST = [
  [12, 30, 3], [22, 62, 2], [31, 18, 2], [38, 74, 3], [47, 40, 2], [55, 22, 2], [61, 66, 3], [69, 34, 2],
  [76, 58, 2], [83, 24, 3], [88, 70, 2], [17, 48, 2], [52, 82, 2], [72, 12, 2], [92, 44, 2], [6, 72, 2],
];

const VaultPoster = ({ compact = false }) => (
  <div className="absolute inset-0 overflow-hidden bg-[radial-gradient(80%_70%_at_50%_35%,#1a1710_0%,#0b0b0e_55%,#060608_100%)]">
    {/* The rim light */}
    <div className="absolute left-1/2 top-[18%] h-[60%] w-[70%] -translate-x-1/2 rounded-full bg-[radial-gradient(closest-side,rgba(216,183,110,0.22),transparent)] blur-2xl" />
    {/* Gold dust */}
    <svg className="absolute inset-0 h-full w-full" viewBox="0 0 100 100" preserveAspectRatio="none">
      {DUST.map(([x, y, r], index) => (
        <circle key={index} cx={x} cy={y} r={r / 10} fill="#F2E1B0" opacity={0.25 + (index % 4) * 0.12} />
      ))}
    </svg>
    {/* The card */}
    <div className="absolute inset-0 flex items-center justify-center [perspective:1100px]">
      <div
        className={`obsidian relative rounded-[18px] ${compact ? 'h-[118px] w-[188px]' : 'h-[214px] w-[340px] xl:h-[252px] xl:w-[400px]'}`}
        style={{ transform: 'rotateX(10deg) rotateY(-18deg) rotateZ(2deg)', animation: 'float 9s ease-in-out infinite' }}
      >
        <div className={`absolute rounded-md bg-gradient-to-br from-gold-light via-gold to-gold-deep shadow-inner ${compact ? 'left-4 top-8 h-6 w-8' : 'left-8 top-16 h-10 w-14 xl:top-20'}`}>
          <div className="absolute inset-1.5 rounded-sm border border-gold-ink/25" />
          <div className="absolute inset-x-1.5 top-1/2 h-px bg-gold-ink/25" />
        </div>
        <p className={`absolute font-display tracking-[0.2em] gold-text ${compact ? 'bottom-4 left-4 text-[11px]' : 'bottom-8 left-8 text-lg'}`}>GLOBAL ATM</p>
        <p className={`absolute numerals tracking-[0.25em] text-ivory-2/70 ${compact ? 'bottom-4 right-4 text-[9px]' : 'bottom-8 right-8 text-xs'}`}>•••• 0000</p>
        <svg className={`absolute text-gold/70 ${compact ? 'right-4 top-4 h-4 w-4' : 'right-8 top-8 h-6 w-6'}`} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round">
          <path d="M8.5 7.5a6.5 6.5 0 0 1 0 9" /><path d="M12 5a10 10 0 0 1 0 14" /><path d="M15.5 2.5a13.5 13.5 0 0 1 0 19" />
        </svg>
      </div>
    </div>
    {/* The dark mirror floor */}
    {!compact && (
      <div className="absolute inset-x-0 bottom-0 h-[34%] bg-gradient-to-b from-transparent via-[rgba(216,183,110,0.035)] to-black/60">
        <div className="absolute inset-x-[15%] top-0 h-px bg-gradient-to-r from-transparent via-gold/30 to-transparent" />
      </div>
    )}
  </div>
);

export default VaultPoster;
