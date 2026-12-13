import React, { useState } from 'react';
import { motion } from 'framer-motion';
import { ExternalLink, Link as LinkIcon, Send, ShieldCheck, Unlink, Wallet as WalletIcon } from 'lucide-react';
import api from '../api/axiosClient';
import {
  queryClient, refreshMoney, useBalances, useConfig, usePaymentPost, useWallet, useWithdrawals,
} from '../api/queries';
import { errorMessage } from '../api/errors';
import { formatAmount, formatTime, shortHex } from '../format';
import { useGlobal } from '../global';
import CrossChainBridge from './CrossChainBridge';

const CARD = 'bg-zinc-950 border border-zinc-800 rounded-3xl p-6 shadow-xl';
const INPUT = 'bg-black border border-zinc-800 text-white px-4 py-3 rounded-xl focus:outline-none focus:border-emerald-500 w-full';
const BUTTON = 'flex items-center justify-center gap-2 bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white px-6 py-3 rounded-xl font-bold';

const STATUS = {
  PENDING: { label: 'Queued', style: 'bg-zinc-500/10 text-zinc-300' },
  SIGNED: { label: 'Sending', style: 'bg-blue-500/10 text-blue-400' },
  SUBMITTED: { label: 'On its way', style: 'bg-amber-500/10 text-amber-400' },
  CONFIRMED: { label: 'Confirmed', style: 'bg-emerald-500/10 text-emerald-400' },
  FAILED: { label: 'Failed, refunded', style: 'bg-red-500/10 text-red-400' },
};

const Message = ({ value }) => value && (
  <p role={value.ok ? 'status' : 'alert'} className={`text-sm font-bold ${value.ok ? 'text-emerald-400' : 'text-red-400'}`}>
    {value.text}
  </p>
);

/** Proves to the server that the wallet is the user's, by having it sign a one-off message. */
const linkWithMetaMask = async (password) => {
  if (!window.ethereum) throw new Error('No wallet extension was found. Install MetaMask and reload.');
  const { BrowserProvider } = await import('ethers');
  const provider = new BrowserProvider(window.ethereum);
  await provider.send('eth_requestAccounts', []);
  const signer = await provider.getSigner();
  const address = await signer.getAddress();
  const { data: challenge } = await api.post('/api/wallet/challenge');
  const signature = await signer.signMessage(challenge.message);
  await api.post('/api/wallet/link', { challengeId: challenge.challengeId, address, signature, password });
};

const LinkedWallet = ({ address }) => {
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);

  const submit = async (event) => {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      if (address) await api.post('/api/wallet/unlink', { password });
      else await linkWithMetaMask(password);
      setPassword('');
      setMessage({ ok: true, text: address ? 'Wallet removed.' : 'Wallet linked.' });
      await queryClient.invalidateQueries({ queryKey: ['wallet'] });
    } catch (error) {
      setMessage({ ok: false, text: errorMessage(error, error.shortMessage || error.message) });
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className={`${CARD} space-y-4`}>
      <h2 className="font-bold text-white text-lg flex items-center gap-2"><LinkIcon className="text-emerald-500" size={20} /> Your wallet</h2>
      {address ? (
        <p className="font-mono text-sm text-zinc-300 break-all bg-black border border-zinc-800 rounded-xl p-3">{address}</p>
      ) : (
        <p className="text-sm text-zinc-500">
          Link the wallet that should receive your ether. It asks you to sign a message, which moves no funds.
        </p>
      )}
      <form onSubmit={submit} className="flex flex-col sm:flex-row gap-3">
        <input type="password" aria-label="Your password" placeholder="Your password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} className={INPUT} required />
        <button type="submit" disabled={busy || !password} className={`${BUTTON} shrink-0`}>
          {address ? <><Unlink size={16} /> Remove</> : <><LinkIcon size={16} /> Link with MetaMask</>}
        </button>
      </form>
      <Message value={message} />
    </section>
  );
};

const SendToWallet = ({ chain, address }) => {
  const [amount, setAmount] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState(null);
  const post = usePaymentPost();

  const submit = async (event) => {
    event.preventDefault();
    setBusy(true);
    setMessage(null);
    try {
      await post('/api/chain/withdrawals', { amount });
      setAmount('');
      setMessage({ ok: true, text: 'Accepted. Follow its progress below.' });
    } catch (error) {
      setMessage({ ok: false, text: errorMessage(error) });
    } finally {
      setBusy(false);
      refreshMoney();
    }
  };

  return (
    <section className={`${CARD} space-y-4`}>
      <h2 className="font-bold text-white text-lg flex items-center gap-2"><Send className="text-emerald-500" size={20} /> Send ETH to your wallet</h2>
      {!chain.enabled ? (
        <p className="text-sm text-zinc-500">On-chain withdrawals are turned off in this deployment.</p>
      ) : (
        <>
          <p className="text-sm text-zinc-500">
            Paid from your ETH balance on {chain.networkName}, at most {Number(chain.maxWithdrawal)} ETH at a time. Test funds only.
          </p>
          <form onSubmit={submit} className="flex flex-col sm:flex-row gap-3">
            <input type="number" inputMode="decimal" step="any" min="0" aria-label="ETH amount to send" placeholder="0.00" value={amount} onChange={(e) => setAmount(e.target.value)} className={`${INPUT} font-mono`} />
            <button type="submit" disabled={busy || !address || !(Number(amount) > 0)} className={`${BUTTON} shrink-0`}>
              <Send size={16} /> Send
            </button>
          </form>
          {!address && <p className="text-sm text-amber-400">Link a wallet first.</p>}
          <Message value={message} />
        </>
      )}
    </section>
  );
};

const Withdrawals = ({ items, privacyMode }) => (
  <section className={CARD}>
    <h2 className="font-bold text-white text-lg mb-4">On-chain withdrawals</h2>
    {items.length === 0 ? (
      <p className="text-zinc-500 text-sm py-6 text-center">Nothing has been sent on-chain yet.</p>
    ) : (
      <div className="overflow-x-auto">
        <table className="w-full text-left text-sm">
          <thead className="text-xs uppercase tracking-widest text-zinc-500">
            <tr><th className="py-2 pr-4">When</th><th className="py-2 pr-4">Amount</th><th className="py-2 pr-4">To</th><th className="py-2 pr-4">Status</th><th className="py-2">Transaction</th></tr>
          </thead>
          <tbody className="divide-y divide-zinc-800/60">
            {items.map((item) => (
              <tr key={item.transactionId}>
                <td className="py-3 pr-4 text-zinc-400 whitespace-nowrap">{formatTime(item.createdAt)}</td>
                <td className="py-3 pr-4 font-mono text-white whitespace-nowrap">{privacyMode ? '••••' : formatAmount(item.amount, 'ETH')}</td>
                <td className="py-3 pr-4 font-mono text-zinc-400" title={item.to}>{shortHex(item.to)}</td>
                <td className="py-3 pr-4"><span className={`px-2 py-1 rounded-md text-xs font-bold whitespace-nowrap ${STATUS[item.status].style}`}>{STATUS[item.status].label}</span></td>
                <td className="py-3 font-mono text-zinc-400">
                  {item.explorerUrl ? (
                    <a href={item.explorerUrl} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 text-emerald-400 hover:underline">
                      {shortHex(item.txHash)} <ExternalLink size={12} />
                    </a>
                  ) : <span title={item.txHash || ''}>{shortHex(item.txHash) || '—'}</span>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    )}
  </section>
);

const Wallet = () => {
  const [tab, setTab] = useState('wallet');
  const { privacyMode } = useGlobal();
  const config = useConfig();
  const balances = useBalances();
  const wallet = useWallet();
  const withdrawals = useWithdrawals();

  const address = wallet.data?.address;
  const show = (value, currency) => (value === undefined ? '…' : privacyMode ? '••••' : formatAmount(value, currency));

  return (
    <motion.div initial={{ opacity: 0, y: 10 }} animate={{ opacity: 1, y: 0 }} className="w-full max-w-[1200px] mx-auto p-4 sm:p-6 lg:p-8 space-y-6">
      <header className={CARD}>
        <h1 className="text-3xl font-black text-white flex items-center gap-3"><ShieldCheck className="text-emerald-500 w-8 h-8" /> Wallet</h1>
        <p className="text-sm text-zinc-500 mt-2">Your balances at the bank, and sending ether out to a wallet of your own.</p>
      </header>

      <div className="flex bg-zinc-950 p-1.5 rounded-2xl border border-zinc-800 max-w-md" role="tablist">
        {[['wallet', 'Wallet', WalletIcon], ['bridge', 'Cross-Chain Bridge', LinkIcon]].map(([id, label, Icon]) => (
          <button key={id} type="button" role="tab" aria-selected={tab === id} onClick={() => setTab(id)} className={`flex-1 flex items-center justify-center gap-2 px-4 py-3 rounded-xl text-sm font-bold ${tab === id ? 'bg-zinc-800 text-emerald-400' : 'text-zinc-500 hover:text-white'}`}>
            <Icon size={16} /> {label}
          </button>
        ))}
      </div>

      {tab === 'bridge' ? <CrossChainBridge /> : (
        <>
          <div className="grid sm:grid-cols-2 gap-4">
            <div className={CARD}>
              <p className="text-xs font-bold text-zinc-500 uppercase tracking-widest">USD balance</p>
              <p className="text-3xl font-black text-white mt-1 font-mono">{show(balances.data?.fiatBalance, 'USD')}</p>
            </div>
            <div className={CARD}>
              <p className="text-xs font-bold text-zinc-500 uppercase tracking-widest">ETH balance</p>
              <p className="text-3xl font-black text-white mt-1 font-mono">{show(balances.data?.cryptoBalance, 'ETH')}</p>
            </div>
          </div>
          {(wallet.error || config.error) && <Message value={{ text: errorMessage(wallet.error || config.error) }} />}
          <div className="grid lg:grid-cols-2 gap-6">
            {wallet.data && <LinkedWallet address={address} />}
            {config.data && <SendToWallet chain={config.data.chain} address={address} />}
          </div>
          <Withdrawals items={withdrawals.data || []} privacyMode={privacyMode} />
        </>
      )}
    </motion.div>
  );
};

export default Wallet;
