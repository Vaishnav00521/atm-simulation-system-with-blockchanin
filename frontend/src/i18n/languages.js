/** The languages of the application; the server's list is assistant/Language.java. */
export const LANGUAGES = [
  { code: 'en', label: 'EN', name: 'English', speech: 'en-US' },
  { code: 'es', label: 'ES', name: 'Español', speech: 'es-ES' },
  { code: 'zh', label: 'ZH', name: '中文', speech: 'zh-CN' },
  { code: 'hi', label: 'HI', name: 'हिंदी', speech: 'hi-IN' },
  { code: 'mr', label: 'MR', name: 'मराठी', speech: 'mr-IN' },
  { code: 'gu', label: 'GU', name: 'ગુજરાતી', speech: 'gu-IN' },
];

export const languageFor = (code) =>
  LANGUAGES.find((language) => language.code === code?.substring(0, 2)) || LANGUAGES[0];
