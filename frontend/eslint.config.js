import js from '@eslint/js'
import globals from 'globals'
import reactHooks from 'eslint-plugin-react-hooks'
import reactRefresh from 'eslint-plugin-react-refresh'
import { defineConfig, globalIgnores } from 'eslint/config'

export default defineConfig([
  globalIgnores(['dist']),
  {
    files: ['**/*.{js,jsx}'],
    extends: [
      js.configs.recommended,
      reactHooks.configs.flat.recommended,
      reactRefresh.configs.vite,
    ],
    languageOptions: {
      ecmaVersion: 2020,
      globals: globals.browser,
      parserOptions: {
        ecmaVersion: 'latest',
        ecmaFeatures: { jsx: true },
        sourceType: 'module',
      },
    },
    rules: {
      // `motion` is only used as <motion.div>, which the core rule does not count as a use
      'no-unused-vars': ['error', { varsIgnorePattern: '^([A-Z_]|motion$)', argsIgnorePattern: '^([A-Z_]|motion$)' }],
      'react-refresh/only-export-components': ['error', { allowConstantExport: true, allowExportNames: ['useGlobal'] }],
      // Existing data-loading effects; to be reworked with the Phase 6 frontend changes
      'react-hooks/set-state-in-effect': 'warn',
    },
  },
  {
    // Run with Node, not in the browser
    files: ['*.config.js', 'e2e/**/*.js', 'scripts/**/*.js'],
    languageOptions: { globals: globals.node },
  },
])
