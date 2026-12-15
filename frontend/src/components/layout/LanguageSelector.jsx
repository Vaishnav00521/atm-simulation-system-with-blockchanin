import React from 'react';
import { useTranslation } from 'react-i18next';
import { languageFor, LANGUAGES } from '../../i18n/languages';

/**
 * Language of the navigation and of the assistant. `compact` is the row in the top bar;
 * otherwise it is a labelled group, as in the phone menu.
 */
const LanguageSelector = ({ compact = false }) => {
  const { t, i18n } = useTranslation();
  const current = languageFor(i18n.language).code;

  const switchLanguage = (code) => {
    i18n.changeLanguage(code);
    localStorage.setItem('preferred_language', code);
  };

  const buttons = (
    <div role="group" aria-label={t('nav.language')} className="flex rounded-full border border-line bg-white/[0.03] p-0.5">
      {LANGUAGES.map((language) => {
        const chosen = current === language.code;
        return (
          <button
            key={language.code}
            type="button"
            title={language.name}
            aria-pressed={chosen}
            onClick={() => switchLanguage(language.code)}
            className={`min-h-[32px] flex-1 rounded-full px-2.5 text-[11px] font-semibold tracking-wide transition-colors duration-quick ${chosen ? 'bg-gold text-gold-ink shadow-[0_0_12px_rgba(216,183,110,0.35)]' : 'text-ivory-3 hover:text-ivory'}`}
          >
            {/* The code is what shows; the language's own name is read out after it. That name is
                drawn with the system's fonts, so no page downloads a script's font just for it */}
            {language.label}<span lang={language.code} className="sr-only" style={{ fontFamily: 'system-ui, sans-serif' }}> {language.name}</span>
          </button>
        );
      })}
    </div>
  );

  if (compact) return buttons;
  return (
    <div>
      <p className="eyebrow mb-2">{t('nav.language')}</p>
      {buttons}
    </div>
  );
};

export default LanguageSelector;
