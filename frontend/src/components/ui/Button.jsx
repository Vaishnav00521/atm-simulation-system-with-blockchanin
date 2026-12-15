const VARIANTS = {
  gold: 'btn-gold',
  ivory: 'btn-ivory',
  glass: 'btn-glass',
  ghost: 'btn-ghost',
  danger: 'btn-danger',
};
const SIZES = { sm: 'btn-sm', md: '', lg: 'btn-lg', icon: 'btn-icon' };

/** The app's buttons. Gold is for the one main action on a screen. */
const Button = ({ variant = 'glass', size = 'md', className = '', type = 'button', children, ...rest }) => (
  <button type={type} className={`btn ${VARIANTS[variant]} ${SIZES[size]} ${className}`} {...rest}>
    {children}
  </button>
);

export default Button;
