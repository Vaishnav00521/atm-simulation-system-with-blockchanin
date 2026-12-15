import { Briefcase, ExternalLink } from 'lucide-react';
import { useTranslation } from 'react-i18next';

// Set when the app is built. Empty means there is no business app to point to.
const BUSINESS_APP_URL = import.meta.env.VITE_CASHFLOW_URL?.trim();

/**
 * A one-way link to the separate cash-flow app. Nothing about the visitor goes with it:
 * no address parameters, no referrer and no access to this window.
 */
export default function BusinessAppLink() {
  const { t } = useTranslation();
  if (!BUSINESS_APP_URL) return null;
  return (
    <a
      href={BUSINESS_APP_URL}
      target="_blank"
      rel="noopener noreferrer"
      data-testid="business-app-link"
      className="group flex items-start gap-3 rounded-card border border-line bg-white/[0.03] px-4 py-3 text-left transition-colors duration-quick hover:border-gold/40 hover:bg-gold/[0.04]"
    >
      <Briefcase size={18} strokeWidth={1.75} aria-hidden="true" className="mt-0.5 shrink-0 text-gold" />
      <span className="min-w-0">
        <span className="flex items-center gap-1.5 text-sm font-medium text-ivory">
          {t('businessApp.title')} <ExternalLink size={12} aria-hidden="true" className="shrink-0 text-ivory-3 transition-transform duration-quick group-hover:-translate-y-0.5 group-hover:translate-x-0.5" />
        </span>
        <span className="mt-0.5 block text-xs text-ivory-3">{t('businessApp.note')}</span>
      </span>
    </a>
  );
}
