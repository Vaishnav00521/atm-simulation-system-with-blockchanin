import { motion } from 'framer-motion';
import { duration, ease, useMotionAllowed } from '../../design/motion';

/**
 * Rises 12 px and turns from 6° to flat as it scrolls into view, once. `delay` staggers a list.
 * With motion turned off it is simply there.
 */
const Reveal = ({ as = 'div', delay = 0, className = '', children, ...rest }) => {
  const allowed = useMotionAllowed();
  const Motion = motion[as] ?? motion.div;
  if (!allowed) {
    const Tag = as;
    return <Tag className={className} {...rest}>{children}</Tag>;
  }
  return (
    <Motion
      initial={{ opacity: 0, y: 12, rotateX: 6 }}
      whileInView={{ opacity: 1, y: 0, rotateX: 0 }}
      viewport={{ once: true, margin: '0px 0px -40px 0px' }}
      transition={{ duration: duration.slow, ease: ease.out, delay }}
      className={className}
      style={{ transformPerspective: 900 }}
      {...rest}
    >
      {children}
    </Motion>
  );
};

export default Reveal;
