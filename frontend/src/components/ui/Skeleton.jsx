/** A placeholder while something loads; a gold sheen passes over it. */
const Skeleton = ({ className = '', style }) => (
  <div aria-hidden="true" className={`skeleton ${className}`} style={style} />
);

export default Skeleton;
