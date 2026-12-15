/**
 * The top of a screen. The screen's name is the h1 in the top bar, so this holds what is said
 * about it, and its actions.
 */
const PageHeader = ({ eyebrow, title, description, actions, children }) => (
  <header className="flex flex-col gap-4 sm:flex-row sm:items-end sm:justify-between">
    <div className="min-w-0">
      {eyebrow && <p className="eyebrow">{eyebrow}</p>}
      {title && <h2 className="mt-1 font-display text-2xl text-ivory sm:text-3xl">{title}</h2>}
      {description && <p className="mt-2 max-w-2xl text-sm leading-relaxed text-ivory-2">{description}</p>}
      {children}
    </div>
    {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
  </header>
);

export default PageHeader;
