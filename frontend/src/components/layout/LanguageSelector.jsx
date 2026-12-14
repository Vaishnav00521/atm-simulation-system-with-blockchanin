import React from 'react';
import { useTranslation } from 'react-i18next';
import { languageFor, LANGUAGES } from '../../i18n/languages';

/** Language of the navigation and of the assistant. */
const LanguageSelector = () => {
  const { t, i18n } = useTranslation();
  const current = languageFor(i18n.language).code;

  const switchLanguage = (code) => {
    i18n.changeLanguage(code);
    localStorage.setItem('preferred_language', code);
  };

  return (
    <div className="px-4 pb-3">
      <p className="text-[9px] text-zinc-500 uppercase tracking-widest font-bold mb-2">{t('nav.language')}</p>
      <div className="grid grid-cols-6 gap-1 bg-zinc-900 border border-zinc-800 rounded-xl p-1">
        {LANGUAGES.map((language) => (
          <button
            key={language.code}
            type="button"
            title={language.name}
            aria-label={language.name}
            aria-pressed={current === language.code}
            onClick={() => switchLanguage(language.code)}
            className={`py-1.5 rounded-lg text-[10px] font-black ${current === language.code ? 'bg-emerald-600 text-white' : 'text-zinc-500 hover:text-zinc-200'}`}
          >
            {language.label}
          </button>
        ))}
      </div>
    </div>
  );
};

export default LanguageSelector;
