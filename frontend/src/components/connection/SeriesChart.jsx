import { useLayoutEffect, useRef, useState } from 'react';
import { motion } from 'framer-motion';
import { duration, ease } from '../../design/motion';

// Two series, checked with the palette validator on the dark surface: normal-vision separation 19.9,
// deutan 15.4. Identity is also in the legend, the totals above and the table view, never colour alone.
export const IN_COLOUR = '#35A685';
export const OUT_COLOUR = '#7C8CE8';

const HEIGHT = 260;
const PAD = { top: 12, right: 8, bottom: 30, left: 52 };
const BAR_GAP = 2;
const radiusTop = (x, y, w, h, r) => {
  const rad = Math.min(r, w / 2, h);
  return h <= 0 ? '' : `M${x},${y + h} V${y + rad} Q${x},${y} ${x + rad},${y} H${x + w - rad} Q${x + w},${y} ${x + w},${y + rad} V${y + h} Z`;
};

const useWidth = (ref) => {
  const [width, setWidth] = useState(0);
  useLayoutEffect(() => {
    const element = ref.current;
    if (!element) return undefined;
    const measure = () => setWidth(element.clientWidth);
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [ref]);
  return width;
};

/** A "nice" top for the axis, and its steps. */
const scaleFor = (max) => {
  if (max <= 0) return { top: 100, step: 25 };
  const magnitude = 10 ** Math.floor(Math.log10(max));
  const options = [1, 2, 2.5, 5, 10].map((m) => m * magnitude);
  const top = options.find((o) => o >= max) ?? max;
  return { top, step: top / 4 };
};

const compact = (value, currency) => new Intl.NumberFormat(currency === 'INR' ? 'en-IN' : 'en-US', {
  style: 'currency', currency, notation: 'compact', maximumFractionDigits: 1,
}).format(value);

const full = (value, currency) => new Intl.NumberFormat(currency === 'INR' ? 'en-IN' : 'en-US', {
  style: 'currency', currency,
}).format(value);

const labelFor = (start, bucket) => new Date(`${start}T00:00:00`).toLocaleDateString(undefined,
  bucket === 'MONTH' ? { month: 'short', year: '2-digit' } : { day: 'numeric', month: 'short' });

/**
 * Money in and out for each day, week or month, as two bars side by side. Drawn here in plain SVG:
 * thin bars with rounded tops on the baseline, a quiet grid, and a tooltip on hover or focus.
 * The figures are the server's; the bars only grow into place.
 */
const SeriesChart = ({ points, currency, bucket }) => {
  const box = useRef(null);
  const width = useWidth(box);
  const [active, setActive] = useState(null);

  const inner = Math.max(0, width - PAD.left - PAD.right);
  const plotHeight = HEIGHT - PAD.top - PAD.bottom;
  const max = Math.max(0, ...points.flatMap((p) => [Number(p.moneyIn), Number(p.moneyOut)]));
  const { top, step } = scaleFor(max);
  const slot = points.length > 0 ? inner / points.length : 0;
  const barWidth = Math.max(2, Math.min(18, (slot - 6) / 2 - BAR_GAP / 2));
  const y = (value) => PAD.top + plotHeight - (value / top) * plotHeight;
  const every = Math.max(1, Math.ceil(72 / Math.max(slot, 1)));
  const shown = active === null ? null : points[active];

  return (
    <div ref={box} className="relative w-full" data-testid="series-chart">
      {width > 0 && (
        <svg width={width} height={HEIGHT} role="group" aria-label={`Money in and out by ${bucket.toLowerCase()}`} onMouseLeave={() => setActive(null)}>
          {[0, 1, 2, 3, 4].map((i) => {
            const value = i * step;
            return (
              <g key={i} aria-hidden="true">
                <line x1={PAD.left} x2={width - PAD.right} y1={y(value)} y2={y(value)} stroke="rgba(255,255,255,0.08)" strokeWidth="1" />
                <text x={PAD.left - 8} y={y(value) + 4} textAnchor="end" fontSize="11" fill="#A8A296">{compact(value, currency)}</text>
              </g>
            );
          })}
          {points.map((point, index) => {
            const x0 = PAD.left + slot * index + (slot - (barWidth * 2 + BAR_GAP)) / 2;
            const heightIn = (Number(point.moneyIn) / top) * plotHeight;
            const heightOut = (Number(point.moneyOut) / top) * plotHeight;
            return (
              <g
                key={point.start}
                tabIndex={0}
                role="img"
                aria-label={`${labelFor(point.start, bucket)}: in ${full(Number(point.moneyIn), currency)}, out ${full(Number(point.moneyOut), currency)}`}
                onMouseEnter={() => setActive(index)}
                onFocus={() => setActive(index)}
                onBlur={() => setActive(null)}
                className="outline-none [&:focus-visible>rect.hit]:stroke-[#D8B76E]"
              >
                {/* A wide, invisible target so that thin bars are easy to hover */}
                <rect className="hit" x={PAD.left + slot * index} y={PAD.top} width={slot} height={plotHeight} fill={active === index ? 'rgba(255,255,255,0.04)' : 'transparent'} stroke="transparent" strokeWidth="2" rx="4" />
                <motion.g
                  initial={{ scaleY: 0 }}
                  animate={{ scaleY: 1, transition: { duration: duration.slow, ease: ease.out, delay: Math.min(index, 12) * 0.02 } }}
                  style={{ transformBox: 'fill-box', transformOrigin: 'bottom' }}
                >
                  <path d={radiusTop(x0, y(Number(point.moneyIn)), barWidth, heightIn, 4)} fill={IN_COLOUR} />
                  <path d={radiusTop(x0 + barWidth + BAR_GAP, y(Number(point.moneyOut)), barWidth, heightOut, 4)} fill={OUT_COLOUR} />
                </motion.g>
                {index % every === 0 && (
                  <text x={PAD.left + slot * index + slot / 2} y={HEIGHT - 10} textAnchor="middle" fontSize="11" fill="#A8A296" aria-hidden="true">{labelFor(point.start, bucket)}</text>
                )}
              </g>
            );
          })}
        </svg>
      )}
      {shown && (
        <div
          role="presentation"
          className="pointer-events-none absolute top-2 z-10 rounded-lg border border-line-strong bg-noir-2 px-3 py-2 text-xs shadow-e3"
          style={{ left: Math.min(Math.max(PAD.left + slot * active + slot / 2 - 70, 0), Math.max(0, width - 150)) }}
        >
          <p className="font-medium text-ivory">{labelFor(shown.start, bucket)}</p>
          <p className="numerals mt-1 text-ivory-2"><span aria-hidden="true" className="mr-1.5 inline-block h-2 w-2 rounded-sm" style={{ background: IN_COLOUR }} />In {full(Number(shown.moneyIn), currency)}</p>
          <p className="numerals text-ivory-2"><span aria-hidden="true" className="mr-1.5 inline-block h-2 w-2 rounded-sm" style={{ background: OUT_COLOUR }} />Out {full(Number(shown.moneyOut), currency)}</p>
        </div>
      )}
    </div>
  );
};

export default SeriesChart;
