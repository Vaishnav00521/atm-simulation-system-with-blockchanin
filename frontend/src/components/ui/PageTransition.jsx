import { motion } from 'framer-motion';
import { pageVariants, useMotionAllowed } from '../../design/motion';

/**
 * A screen arriving: it rises 8 px and sharpens from a slight blur. Give it a `key` per route.
 * The old screen is not held back for an exit, so a tap is never kept waiting.
 */
const PageTransition = ({ className = '', children }) => {
  const allowed = useMotionAllowed();
  return (
    <motion.div variants={pageVariants(allowed)} initial="initial" animate="animate" className={className}>
      {children}
    </motion.div>
  );
};

export default PageTransition;
