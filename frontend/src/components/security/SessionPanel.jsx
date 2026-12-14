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
    <div className="bg-black border border-zinc-800 p-5 rounded-2xl flex flex-col sm:flex-row sm:justify-between sm:items-center gap-4">
      <div>
        <h4 className="text-white font-bold flex items-center gap-2"><LogOut className="text-emerald-500" size={18} /> Sessions</h4>
        <p className="text-sm text-zinc-500 mt-1">End every session on every device, including this one.</p>
        {message && <p role="alert" className="text-sm text-red-400 mt-1">{message}</p>}
      </div>
      <button type="button" onClick={signOut} className="bg-red-500/10 text-red-400 border border-red-500/20 hover:bg-red-600 hover:text-white px-4 py-2 rounded-lg text-sm font-bold">
        Sign out everywhere
      </button>
    </div>
  );
};

export default SessionPanel;
