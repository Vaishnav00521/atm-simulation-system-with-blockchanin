import axios from 'axios';
import { clearSession, getSession, setSession } from './session';

const host = window.location.hostname;
const isLocal = host === 'localhost' || host === '127.0.0.1';
// Locally the API is addressed by the same host name as the page, so that the
// refresh cookie counts as same-site
export const API_URL = import.meta.env.VITE_API_URL
  || (isLocal ? `http://${host}:8081` : 'https://global-atm-backend.onrender.com');

const apiClient = axios.create({
  baseURL: API_URL,
  withCredentials: true,
  headers: {
    'Content-Type': 'application/json',
    // Required by the cookie endpoints: another site cannot send it
    'X-Requested-With': 'XMLHttpRequest',
  },
});

apiClient.interceptors.request.use((config) => {
  const token = getSession()?.token;
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

// A 401 from these means what it says; anywhere else the access token may just have expired
const ANONYMOUS = [
  '/api/auth/login',
  '/api/auth/register',
  '/api/auth/precheck',
  '/api/auth/refresh',
  '/api/auth/logout',
  '/api/auth/webauthn/authenticate/start',
  '/api/auth/webauthn/authenticate/finish',
];

let refreshing = null;

/** Gets a new access token using the refresh cookie. Resolves to false if signed out. */
export const refreshSession = () => {
  if (!refreshing) {
    const request = () => apiClient.post('/api/auth/refresh')
      .then(({ data }) => {
        setSession(data);
        return true;
      })
      .catch((error) => {
        // A network failure says nothing about the session; only a refusal ends it
        if ([401, 403].includes(error.response?.status)) clearSession();
        return false;
      });
    // One tab at a time, so that two tabs do not use the same refresh token
    const locked = navigator.locks ? navigator.locks.request('atm-refresh', request) : request();
    refreshing = locked.finally(() => {
      refreshing = null;
    });
  }
  return refreshing;
};

apiClient.interceptors.response.use(
  (response) => response,
  async (error) => {
    const { config, response } = error;
    if (response?.status === 401 && config && !config.retried && !ANONYMOUS.includes(config.url)) {
      if (await refreshSession()) {
        return apiClient({ ...config, retried: true });
      }
    }
    return Promise.reject(error);
  },
);

export default apiClient;
