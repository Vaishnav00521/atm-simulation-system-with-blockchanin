// The Phase 0 interview page (interviews.html). Development only: `npm run build` builds
// index.html alone, so this never ships to customers.
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import markdown from '../../../docs/PHASE_0_INTERVIEWS.md?raw';
import Interviews from './Interviews';
import '../styles/tokens.css';
import '../styles/base.css';
import '../styles/components.css';
import '../styles/motion.css';
import './interviews.css';

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <Interviews markdown={markdown} />
  </StrictMode>,
);
