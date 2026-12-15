const TONES = {
  gold: 'text-gold bg-gold/10 border-gold/25',
  jade: 'text-jade bg-jade/10 border-jade/25',
  garnet: 'text-garnet bg-garnet/10 border-garnet/30',
  ochre: 'text-ochre bg-ochre/10 border-ochre/30',
  neutral: 'text-ivory-2 bg-white/5 border-line-strong',
};
const DOTS = { gold: 'bg-gold', jade: 'bg-jade', garnet: 'bg-garnet', ochre: 'bg-ochre', neutral: 'bg-ivory-3' };

/** A status pill with a coloured dot, so the meaning never rests on colour alone. */
const Badge = ({ tone = 'neutral', dot = true, className = '', children, ...rest }) => (
  <span className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-semibold whitespace-nowrap ${TONES[tone]} ${className}`} {...rest}>
    {dot && <span aria-hidden="true" className={`h-1.5 w-1.5 rounded-full ${DOTS[tone]}`} />}
    {children}
  </span>
);

export default Badge;
