import axios from 'axios';
import { clearSession, getSession, setSession } from './session';

// The web server forwards /api to the API, so to the browser they are one site: the cookies
// are first-party and can be SameSite=Strict
const API_URL = import.meta.env.VITE_API_URL || '';

const apiClient = axios.create({
  baseURL: API_URL,
  withCredentials: true,
  headers: { 'Content-Type': 'application/json' },
});

// Required with the refresh cookie: only this site's pages can read it and repeat it
const csrfToken = () => document.cookie.match(/(?:^|; )atm_csrf=([^;]+)/)?.[1];

apiClient.interceptors.request.use((config) => {
  const token = getSession()?.token;
  if (token) config.headers.Authorization = `Bearer ${token}`;
  const csrf = csrfToken();
  if (csrf) config.headers['X-CSRF-Token'] = csrf;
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

const KEEP_ALIVE_MS = 30_000;
let keptAlive = 0;

/** The server ends a session left idle, so it is told while the person is using the app. */
export const keepSessionAlive = () => {
  if (!getSession() || Date.now() - keptAlive < KEEP_ALIVE_MS) return;
  keptAlive = Date.now();
  // A refusal is dealt with below, like any other request's; a lost connection is retried later
  apiClient.post('/api/auth/keep-alive').catch(() => {});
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
