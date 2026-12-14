import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';
import { languageFor, LANGUAGES } from './languages';

const files = import.meta.glob('./locales/*.json', { eager: true, import: 'default' });

i18n
  .use(initReactI18next)
  .init({
    resources: Object.fromEntries(
      LANGUAGES.map(({ code }) => [code, { translation: files[`./locales/${code}.json`] }]),
    ),
    lng: languageFor(localStorage.getItem('preferred_language') || navigator.language).code,
    fallbackLng: 'en',
    interpolation: { escapeValue: false },
  });

const markLanguage = (code) => {
  document.documentElement.lang = code;
};
markLanguage(i18n.language);
i18n.on('languageChanged', markLanguage);

export default i18n;
