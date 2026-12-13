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
      className="flex items-start gap-3 rounded-xl border border-zinc-800 bg-zinc-900 px-4 py-3 text-left transition-colors hover:border-emerald-500/40"
    >
      <Briefcase size={18} className="mt-0.5 shrink-0 text-emerald-500" />
      <span className="min-w-0">
        <span className="flex items-center gap-1.5 text-sm font-bold text-white">
          {t('businessApp.title')} <ExternalLink size={12} className="shrink-0 text-zinc-500" />
        </span>
        <span className="mt-0.5 block text-xs text-zinc-400">{t('businessApp.note')}</span>
      </span>
    </a>
  );
}
