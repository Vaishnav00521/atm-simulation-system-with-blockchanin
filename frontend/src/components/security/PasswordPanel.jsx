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
    <form id="security-password" onSubmit={submit} className="space-y-4 rounded-card border border-line bg-noir/60 p-5">
      <div>
        <h3 className="flex items-center gap-2 font-medium text-ivory"><KeyRound size={18} aria-hidden="true" className="text-gold" /> Password</h3>
        <p className="mt-1 text-sm text-ivory-2">Changing it signs you out on every device.</p>
      </div>
      <div className="grid gap-3 sm:grid-cols-2">
        {FIELDS.map((field) => (
          <input
            key={field.id}
            type="password"
            aria-label={field.label}
            placeholder={field.label}
            autoComplete={field.autoComplete}
            value={form[field.id]}
            onChange={(e) => setForm({ ...form, [field.id]: e.target.value })}
            className={`field ${field.id === 'code' ? 'sm:col-span-2' : ''}`}
          />
        ))}
      </div>
      {error && <p role="alert" className="note note-error nudge">{error}</p>}
      <button type="submit" disabled={saving || !form.password || !form.newPassword} className="btn btn-glass">
        {saving ? 'Changing...' : 'Change password'}
      </button>
    </form>
  );
};

export default PasswordPanel;
