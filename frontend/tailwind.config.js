/** @type {import('tailwindcss').Config} */
// The values of src/design/tokens.css. Colours are written out (not var()) so that Tailwind's
// opacity modifiers, such as bg-gold/10, work; keep them equal to the tokens.
export default {
  content: ['./index.html', './src/**/*.{js,ts,jsx,tsx}'],
  theme: {
    extend: {
      colors: {
        noir: { DEFAULT: '#08080B', 1: '#111116', 2: '#18181F', 3: '#20202A' },
        ivory: { DEFAULT: '#F3EEE3', 2: '#A8A296', 3: '#8C8679' },
        gold: { DEFAULT: '#D8B76E', deep: '#B48D3E', light: '#F2E1B0', ink: '#14110A' },
        jade: '#43B98F',
        garnet: '#F0646A',
        ochre: '#F0AE45',
        line: { DEFAULT: 'rgba(255, 255, 255, 0.08)', strong: 'rgba(255, 255, 255, 0.14)' },
      },
      fontFamily: {
        sans: ['var(--font-ui)'],
        display: ['var(--font-display)'],
      },
      borderRadius: {
        input: 'var(--radius-input)',
        card: 'var(--radius-card)',
        dialog: 'var(--radius-dialog)',
      },
      boxShadow: {
        e1: 'var(--e1)',
        e2: 'var(--e2)',
        e3: 'var(--e3)',
        e4: 'var(--e4)',
        'glow-gold': 'var(--glow-gold)',
      },
      transitionTimingFunction: {
        out: 'var(--ease-out)',
        in: 'var(--ease-in)',
        'in-out': 'var(--ease-in-out)',
      },
      transitionDuration: {
        instant: '90ms',
        quick: '160ms',
        base: '240ms',
        slow: '480ms',
      },
    },
  },
  plugins: [],
};
