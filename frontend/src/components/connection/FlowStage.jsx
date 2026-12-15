import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { AnimatePresence, motion } from 'framer-motion';
import { duration, ease, useMotionAllowed } from '../../design/motion';
import { kindLabel, MONEY_IN } from './labels';
import { useCoins, WAIT_AT } from './useCoins';

const COIN = 112; // room the label needs along the pipe, in pixels

/** Pixels along the pipe, kept up to date as the window changes. */
const useLength = (ref, vertical) => {
  const [length, setLength] = useState(0);
  useLayoutEffect(() => {
    const element = ref.current;
    if (!element) return undefined;
    const measure = () => setLength(vertical ? element.clientHeight : element.clientWidth);
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => observer.disconnect();
  }, [ref, vertical]);
  return length;
};

const useVertical = () => {
  const [vertical, setVertical] = useState(() => typeof window !== 'undefined' && !window.matchMedia('(min-width: 640px)').matches);
  useEffect(() => {
    const query = window.matchMedia('(min-width: 640px)');
    const change = () => setVertical(!query.matches);
    query.addEventListener('change', change);
    return () => query.removeEventListener('change', change);
  }, []);
  return vertical;
};

const Coin = ({ coin, length, vertical, onDone }) => {
  const axis = vertical ? 'y' : 'x';
  const end = Math.max(0, length - COIN);
  const start = coin.from * end;
  const tone = coin.phase === 'wait' ? 'bg-ochre text-gold-ink'
    : coin.phase === 'dead' ? 'bg-garnet text-gold-ink'
      : MONEY_IN.has(coin.kind) ? 'bg-jade text-gold-ink' : 'bg-gold text-gold-ink';
  const target = coin.phase === 'arrive' ? end : WAIT_AT * end;
  const travel = { duration: coin.phase === 'arrive' ? 1.6 : 1.2, ease: ease.out };
  const animate = coin.phase === 'dead'
    ? { [axis]: target, opacity: 0, ...(vertical ? { x: 0 } : { y: 70 }), transition: { [axis]: travel, opacity: { delay: 0.9, duration: 0.5 }, y: { delay: 0.9, duration: 0.6, ease: ease.in } } }
    : coin.phase === 'wait'
      ? { [axis]: target, opacity: 1, transition: travel }
      : { [axis]: target, opacity: [1, 1, 0], transition: { [axis]: travel, opacity: { duration: 1.6, times: [0, 0.85, 1] } } };
  return (
    <motion.div
      aria-hidden="true"
      initial={{ [axis]: start, opacity: coin.from ? 1 : 0 }}
      animate={animate}
      exit={{ opacity: 0, transition: { duration: duration.quick } }}
      onAnimationComplete={() => (coin.phase === 'wait' ? undefined : onDone(coin.id, coin.phase))}
      data-testid={`coin-${coin.phase}`}
      className={`absolute z-10 rounded-full px-3 py-1 text-xs font-semibold shadow-e2 ${vertical ? 'left-1/2 -translate-x-1/2' : 'top-1/2 -mt-3.5'} ${tone}`}
      style={{ width: COIN - 8, textAlign: 'center', ...(vertical ? { top: 0 } : { left: 0 }) }}
    >
      {kindLabel(coin.kind)}
    </motion.div>
  );
};

const Node = ({ tone, children }) => (
  <div className={`grid h-24 w-24 shrink-0 place-items-center rounded-full border-2 font-display text-xs font-semibold tracking-[0.12em] ${tone}`}>
    {children}
  </div>
);

/**
 * Direction A, "The Pipeline": the bank on one end, Dueflow on the other, a line between them, and each
 * payment a coin that travels it. The motion is the explanation; with motion turned off the pipe is
 * still, and the list beside it and the spoken line say the same things.
 */
const FlowStage = ({ events, state, dueflowSays }) => {
  const allowed = useMotionAllowed();
  const vertical = useVertical();
  const pipe = useRef(null);
  const length = useLength(pipe, vertical);
  const { coins, arrivals, said, finish } = useCoins(events, allowed);
  const stuck = state === 'ERROR' || coins.some((coin) => coin.phase === 'wait');
  const paused = state === 'PAUSED';

  const line = stuck ? 'border-ochre/70' : paused ? 'border-ivory-3' : 'border-transparent';
  return (
    <div className={`flex items-center gap-4 ${vertical ? 'flex-col' : 'min-h-[200px]'}`} data-testid="flow-stage">
      <div className="text-center">
        <Node tone="border-gold text-ivory shadow-[0_0_0_6px_rgba(216,183,110,0.08),0_0_30px_rgba(216,183,110,0.15)]">BANK</Node>
        <p className="mt-2 text-sm font-medium text-ivory">Demo Bank</p>
        <p className="text-xs text-ivory-3">Your account</p>
      </div>

      <div
        ref={pipe}
        aria-hidden="true"
        data-testid="pipe"
        className={`relative ${vertical ? 'h-44 w-12' : 'h-12 flex-1'}`}
      >
        {/* The line: gold to emerald when all is well, dashed amber when something waits, dashed grey when paused */}
        <span className={`absolute ${vertical ? 'inset-y-0 left-1/2 w-0 -translate-x-1/2 border-l-2' : 'inset-x-0 top-1/2 h-0 -translate-y-1/2 border-t-2'} ${stuck || paused ? `border-dashed ${line}` : 'border-solid'}`} style={stuck || paused ? undefined : { borderImage: `linear-gradient(${vertical ? '180deg' : '90deg'}, #D8B76E, #3FAE8C) 1`, opacity: 0.7 }} />
        <AnimatePresence>
          {allowed && length > 0 && coins.map((coin) => (
            <Coin key={`${coin.id}-${coin.phase}`} coin={coin} length={length} vertical={vertical} onDone={finish} />
          ))}
        </AnimatePresence>
      </div>

      <div className="text-center">
        <div className="relative">
          <Node tone="border-[#3FAE8C] text-[#7FE0BF] shadow-[0_0_0_6px_rgba(63,174,140,0.08),0_0_30px_rgba(63,174,140,0.15)]">DUEFLOW</Node>
          {allowed && arrivals > 0 && (
            <motion.span
              key={arrivals}
              aria-hidden="true"
              initial={{ opacity: 0.8, scale: 1 }}
              animate={{ opacity: 0, scale: 1.7, transition: { duration: 0.9, ease: ease.out } }}
              className="pointer-events-none absolute inset-0 rounded-full border-2 border-[#3FAE8C]"
            />
          )}
        </div>
        <p className="mt-2 text-sm font-medium text-ivory">Dueflow</p>
        <p className="text-xs text-ivory-3" data-testid="dueflow-says">{dueflowSays}</p>
      </div>

      <p role="status" className="sr-only" data-testid="flow-said">{said}</p>
    </div>
  );
};

export default FlowStage;
