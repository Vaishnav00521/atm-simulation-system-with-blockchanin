import { useState } from 'react';
import { LogOut } from 'lucide-react';
import { useAuth } from '../../context/authContext';

const SessionPanel = () => {
  const { logoutEverywhere } = useAuth();
  const [message, setMessage] = useState('');

  const signOut = async () => {
    try {
      await logoutEverywhere();
    } catch (err) {
      setMessage(err.response?.data?.message || 'Could not sign out. Try again.');
    }
  };

  return (
    <div className="flex flex-col gap-4 rounded-card border border-line bg-noir/60 p-5 sm:flex-row sm:items-center sm:justify-between">
      <div>
        <h3 className="flex items-center gap-2 font-medium text-ivory"><LogOut size={18} aria-hidden="true" className="text-gold" /> Sessions</h3>
        <p className="mt-1 text-sm text-ivory-2">End every session on every device, including this one.</p>
        {message && <p role="alert" className="mt-1 text-sm text-garnet">{message}</p>}
      </div>
      <button type="button" onClick={signOut} className="btn btn-danger">
        Sign out everywhere
      </button>
    </div>
  );
};

export default SessionPanel;
