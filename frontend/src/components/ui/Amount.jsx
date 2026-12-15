import { useEffect } from 'react';
import { animate, motion, useMotionValue, useTransform } from 'framer-motion';
import { ease, useMotionAllowed } from '../../design/motion';
import { formatAmount } from '../../lib/format';

export const HIDDEN = '••••';

/**
 * An amount of money, as the server gave it. When it changes, the digits roll to the new value:
 * the server has already confirmed it, so the roll is never ahead of the truth. In privacy mode
 * it shows dots and does not roll; with motion turned off it changes at once.
 *
 * The rolling digits are drawing only: the text it settles on is the server's figure, formatted.
 */
const Amount = ({ value, currency, hidden = false, as: Tag = 'span', className = '', placeholder = '—', ...rest }) => {
  const allowed = useMotionAllowed();
  const known = value !== undefined && value !== null && value !== '';
  const target = known ? Number(value) : 0;
  const shown = useMotionValue(target);
  const text = useTransform(shown, (current) => formatAmount(current, currency));

  useEffect(() => {
    if (!allowed || hidden || !Number.isFinite(target)) {
      shown.set(target);
      return undefined;
    }
    const controls = animate(shown, target, { duration: 0.6, ease: ease.out });
    return () => controls.stop();
  }, [allowed, hidden, shown, target]);

  const Motion = motion[Tag] ?? motion.span;
  if (!known) return <Tag className={className} {...rest}>{placeholder}</Tag>;
  if (hidden) return <Tag className={className} {...rest}>{HIDDEN}</Tag>;
  return <Motion className={`numerals ${className}`} {...rest}>{text}</Motion>;
};

export default Amount;
