/** What a list shows when it has nothing in it. */
const EmptyState = ({ icon: Icon, title, children, className = '' }) => (
  <div className={`flex flex-col items-center justify-center gap-3 px-6 py-12 text-center ${className}`}>
    {Icon && (
      <span className="grid h-14 w-14 place-items-center rounded-full border border-gold/25 bg-gold/5 text-gold">
        <Icon size={24} strokeWidth={1.75} aria-hidden="true" />
      </span>
    )}
    {title && <p className="font-display text-lg text-ivory">{title}</p>}
    {children && <div className="max-w-sm text-sm text-ivory-2">{children}</div>}
  </div>
);

export default EmptyState;
