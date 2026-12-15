import { motion, useMotionTemplate, useMotionValue, useSpring, useTransform } from 'framer-motion';
import { spring, useFinePointer, useMotionAllowed } from '../../design/motion';

/**
 * Tilts its contents up to `max` degrees toward the pointer, with a glare that follows it.
 * Only with a mouse or trackpad, and only when motion is allowed; otherwise it is a plain box.
 */
const Tilt = ({ max = 6, glare = true, className = '', children, ...rest }) => {
  const allowed = useMotionAllowed();
  const fine = useFinePointer();
  const x = useMotionValue(0.5);
  const y = useMotionValue(0.5);
  const rotateX = useSpring(useTransform(y, [0, 1], [max, -max]), spring);
  const rotateY = useSpring(useTransform(x, [0, 1], [-max, max]), spring);
  const glareX = useTransform(x, (value) => `${value * 100}%`);
  const glareY = useTransform(y, (value) => `${value * 100}%`);
  const light = useMotionTemplate`radial-gradient(420px circle at ${glareX} ${glareY}, rgba(242,225,176,0.16), transparent 45%)`;

  if (!allowed || !fine) return <div className={className} {...rest}>{children}</div>;

  const move = (event) => {
    const box = event.currentTarget.getBoundingClientRect();
    x.set((event.clientX - box.left) / box.width);
    y.set((event.clientY - box.top) / box.height);
  };
  const leave = () => {
    x.set(0.5);
    y.set(0.5);
  };

  return (
    <div className="[perspective:1000px]">
      <motion.div
        onPointerMove={move}
        onPointerLeave={leave}
        style={{ rotateX, rotateY, transformStyle: 'preserve-3d' }}
        className={`relative ${className}`}
        {...rest}
      >
        {children}
        {glare && <motion.div aria-hidden="true" className="pointer-events-none absolute inset-0 z-[2] rounded-[inherit]" style={{ background: light }} />}
      </motion.div>
    </div>
  );
};

export default Tilt;
