import { useState } from 'react';
import { KeyRound } from 'lucide-react';
import api from '../../api/axiosClient';
import { clearSession } from '../../api/session';

const FIELDS = [
  { id: 'password', label: 'Current password', autoComplete: 'current-password' },
  { id: 'newPassword', label: 'New password', autoComplete: 'new-password' },
  { id: 'code', label: 'Authenticator or recovery code (if two-factor is on)', autoComplete: 'one-time-code' },
];

const EMPTY = { password: '', newPassword: '', code: '' };

const PasswordPanel = () => {
  const [form, setForm] = useState(EMPTY);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  const submit = async (event) => {
    event.preventDefault();
    setSaving(true);
    setError('');
    try {
      await api.post('/api/auth/password', form);
      // Every session has ended, this one too
      clearSession({ everyTab: true });
    } catch (err) {
      setError(err.response?.data?.message || 'Could not change the password. Try again.');
      setSaving(false);
    }
  };

  return (
    <form onSubmit={submit} className="bg-black border border-zinc-800 p-5 rounded-2xl space-y-4">
      <div>
        <h4 className="text-white font-bold flex items-center gap-2"><KeyRound className="text-emerald-500" size={18} /> Password</h4>
        <p className="text-sm text-zinc-500 mt-1">Changing it signs you out on every device.</p>
      </div>
      {FIELDS.map((field) => (
        <input
          key={field.id}
          type={field.id === 'code' ? 'text' : 'password'}
          aria-label={field.label}
          placeholder={field.label}
          autoComplete={field.autoComplete}
          value={form[field.id]}
          onChange={(e) => setForm({ ...form, [field.id]: e.target.value })}
          className="w-full bg-zinc-950 border border-zinc-700 rounded-xl px-4 py-3 text-white text-sm focus:outline-none focus:border-emerald-500"
        />
      ))}
      {error && <p role="alert" className="text-sm text-red-400">{error}</p>}
      <button type="submit" disabled={saving || !form.password || !form.newPassword} className="bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white px-5 py-3 rounded-xl font-bold text-sm">
        {saving ? 'Changing...' : 'Change password'}
      </button>
    </form>
  );
};

export default PasswordPanel;
