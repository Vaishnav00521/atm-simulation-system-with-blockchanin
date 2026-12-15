import { motion } from 'framer-motion';
import { useMotionAllowed } from '../../design/motion';

/**
 * A ring that fills to `value` per cent: the share of a limit used, for example.
 * It is a progress bar for screen readers, named by `label`.
 */
const Gauge = ({ value, label, size = 112, stroke = 8, tone, children }) => {
  const allowed = useMotionAllowed();
  const share = Math.max(0, Math.min(100, value || 0));
  const radius = (size - stroke) / 2;
  const colour = tone || (share > 80 ? 'var(--amber)' : 'var(--gold)');
  return (
    <div
      role="progressbar"
      aria-label={label}
      aria-valuenow={Math.round(share)}
      aria-valuemin={0}
      aria-valuemax={100}
      className="relative shrink-0"
      style={{ width: size, height: size }}
    >
      <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`} className="-rotate-90" aria-hidden="true">
        <circle cx={size / 2} cy={size / 2} r={radius} fill="none" stroke="rgba(255,255,255,0.07)" strokeWidth={stroke} />
        <motion.circle
          cx={size / 2}
          cy={size / 2}
          r={radius}
          fill="none"
          stroke={colour}
          strokeWidth={stroke}
          strokeLinecap="round"
          initial={allowed ? { pathLength: 0 } : false}
          animate={{ pathLength: share / 100 }}
          transition={{ duration: 0.7, ease: [0.22, 1, 0.36, 1] }}
          style={{ filter: `drop-shadow(0 0 6px ${colour === 'var(--gold)' ? 'rgba(216,183,110,0.45)' : 'rgba(240,174,69,0.45)'})` }}
        />
      </svg>
      <div className="absolute inset-0 flex flex-col items-center justify-center text-center">{children}</div>
    </div>
  );
};

export default Gauge;
