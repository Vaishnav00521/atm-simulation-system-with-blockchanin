import { useEffect, useMemo, useState, useSyncExternalStore } from 'react';
import api, { refreshSession } from '../api/axiosClient';
import { clearSession, getSession, subscribe } from '../api/session';
import { AuthContext } from './authContext';

const logout = async () => {
  try {
    await api.post('/api/auth/logout');
  } finally {
    clearSession({ everyTab: true });
  }
};

/** Ends every session of this user, on every device. */
const logoutEverywhere = async () => {
  await api.post('/api/auth/logout-all');
  clearSession({ everyTab: true });
};

const AuthProvider = ({ children }) => {
  const user = useSyncExternalStore(subscribe, getSession);
  const [restoring, setRestoring] = useState(true);

  useEffect(() => {
    // Left behind by earlier versions, which kept the token in storage
    ['fintech_jwt', 'fintech_username', 'anti_phishing_phrase'].forEach((key) => localStorage.removeItem(key));
    refreshSession().finally(() => setRestoring(false));
  }, []);

  const value = useMemo(
    () => ({ user, restoring, isAuthenticated: !!user, logout, logoutEverywhere }),
    [user, restoring],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
};

export default AuthProvider;
