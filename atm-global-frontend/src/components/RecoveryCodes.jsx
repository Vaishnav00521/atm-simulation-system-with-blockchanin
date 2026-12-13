/** Shown once: the server keeps only hashes of these. */
const RecoveryCodes = ({ codes }) => (
  <div className="space-y-3">
    <p className="text-amber-400 text-sm font-bold">
      Save these recovery codes somewhere safe. Each works once if you lose your phone,
      and they will not be shown again.
    </p>
    <ul data-testid="recovery-codes" className="grid grid-cols-1 sm:grid-cols-2 gap-2 font-mono text-xs text-emerald-400">
      {codes.map((code) => (
        <li key={code} className="bg-black border border-zinc-800 rounded-lg px-3 py-2">{code}</li>
      ))}
    </ul>
  </div>
);

export default RecoveryCodes;
