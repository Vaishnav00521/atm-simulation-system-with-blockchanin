const ELEVATION = { 1: 'shadow-e1', 2: 'shadow-e2', 3: 'shadow-e3', 4: 'shadow-e4' };

/** A raised surface. `as` picks the element: section, li, article… */
const Card = ({ as: Tag = 'div', elevation = 2, className = '', children, ...rest }) => (
  <Tag className={`surface ${ELEVATION[elevation]} ${className}`} {...rest}>{children}</Tag>
);

export default Card;
