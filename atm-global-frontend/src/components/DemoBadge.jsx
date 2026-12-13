import React from 'react';
import { FlaskConical } from 'lucide-react';

/** Marks a screen whose figures are made up, so they are not taken for real ones. */
const DemoBadge = ({ children = 'Sample data for illustration. Nothing here is live.' }) => (
  <div role="note" className="flex items-start gap-3 bg-amber-500/10 border border-amber-500/30 text-amber-300 rounded-2xl px-4 py-3 text-sm font-bold">
    <FlaskConical size={18} className="shrink-0 mt-0.5" />
    <span><span className="uppercase tracking-widest mr-2">Demo</span>{children}</span>
  </div>
);

export default DemoBadge;
