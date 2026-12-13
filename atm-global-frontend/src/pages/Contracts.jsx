import React, { useState } from 'react';
import { motion } from 'framer-motion';
import { Check, Copy, ExternalLink, FileText } from 'lucide-react';
import { useConfig } from '../api/queries';
import { errorMessage } from '../api/errors';

const CARD = 'bg-zinc-950 border border-zinc-800 rounded-3xl p-6 shadow-xl';

// contracts/src/GlobalATM.sol
const FUNCTIONS = [
  ['deposit()', 'anyone', 'Adds ether to the treasury.'],
  ['payOut(reference, to, amount)', 'operator (the server)', 'Pays a withdrawal. Each reference is paid at most once.'],
  ['withdraw(amount)', 'owner', 'Returns treasury funds to the owner.'],
  ['setOperator(address)', 'owner', 'Replaces the key the server pays with.'],
  ['setPaused(bool)', 'owner', 'Stops or resumes payouts.'],
  ['transferOwnership(address)', 'owner', 'Hands the contract to another owner.'],
];

const Contracts = () => {
  const config = useConfig();
  const [copied, setCopied] = useState(false);
  const chain = config.data?.chain;
  const explorer = chain?.explorerUrl && chain.contractAddress
    ? `${chain.explorerUrl.replace(/\/+$/, '')}/address/${chain.contractAddress}`
    : null;

  const copy = async () => {
    await navigator.clipboard.writeText(chain.contractAddress);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  };

  return (
    <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} className="w-full max-w-[1100px] mx-auto p-4 sm:p-6 lg:p-8 space-y-6">
      <header className={CARD}>
        <h1 className="text-3xl font-black text-white flex items-center gap-3"><FileText className="text-emerald-500 w-8 h-8" /> Smart Contracts</h1>
        <p className="text-sm text-zinc-500 mt-2">
          GlobalATM is the bank&apos;s treasury on-chain. Your balances are kept on the bank&apos;s ledger; the contract
          only pays out withdrawals the ledger has already debited.
        </p>
      </header>

      {config.error && <p role="alert" className="text-sm font-bold text-red-400">{errorMessage(config.error)}</p>}

      {chain && (
        <section className={CARD} aria-label="Deployment">
          {chain.enabled ? (
            <dl className="grid sm:grid-cols-2 gap-4 text-sm">
              <div><dt className="text-zinc-500">Network</dt><dd className="text-white font-bold">{chain.networkName} (chain {chain.chainId})</dd></div>
              <div><dt className="text-zinc-500">Largest withdrawal</dt><dd className="text-white font-bold">{Number(chain.maxWithdrawal)} ETH</dd></div>
              <div className="sm:col-span-2">
                <dt className="text-zinc-500">Address</dt>
                <dd className="flex flex-wrap items-center gap-3 mt-1">
                  <span className="font-mono text-white break-all">{chain.contractAddress}</span>
                  <button type="button" onClick={copy} className="flex items-center gap-1 text-xs font-bold text-zinc-300 bg-zinc-900 border border-zinc-800 px-2 py-1 rounded-lg">
                    {copied ? <Check size={12} /> : <Copy size={12} />} {copied ? 'Copied' : 'Copy'}
                  </button>
                  {explorer && (
                    <a href={explorer} target="_blank" rel="noreferrer" className="flex items-center gap-1 text-xs font-bold text-emerald-400 hover:underline">
                      View on explorer <ExternalLink size={12} />
                    </a>
                  )}
                </dd>
              </div>
            </dl>
          ) : (
            <p className="text-sm text-zinc-400">On-chain withdrawals are turned off in this deployment, so no contract is in use.</p>
          )}
        </section>
      )}

      <section className={CARD}>
        <h2 className="font-bold text-white text-lg mb-4">Functions</h2>
        <div className="overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead className="text-xs uppercase tracking-widest text-zinc-500">
              <tr><th className="py-2 pr-4">Function</th><th className="py-2 pr-4">Who may call it</th><th className="py-2">What it does</th></tr>
            </thead>
            <tbody className="divide-y divide-zinc-800/60">
              {FUNCTIONS.map(([name, who, what]) => (
                <tr key={name}>
                  <td className="py-3 pr-4 font-mono text-emerald-400 whitespace-nowrap">{name}</td>
                  <td className="py-3 pr-4 text-zinc-400 whitespace-nowrap">{who}</td>
                  <td className="py-3 text-zinc-300">{what}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </motion.div>
  );
};

export default Contracts;
