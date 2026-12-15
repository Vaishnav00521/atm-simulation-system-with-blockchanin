/** Frosted glass over the ambient background, with an edge that catches the light. */
const GlassPanel = ({ as: Tag = 'div', className = '', children, ...rest }) => (
  <Tag className={`glass glass-edge rounded-dialog ${className}`} {...rest}>{children}</Tag>
);

export default GlassPanel;
