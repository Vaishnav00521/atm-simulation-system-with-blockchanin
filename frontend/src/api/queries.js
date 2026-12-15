import { useRef } from 'react';
import { keepPreviousData, QueryClient, useQuery } from '@tanstack/react-query';
import api from './axiosClient';
import { getSession, subscribe } from './session';

export const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: 1, staleTime: 10_000 } },
});

// Nothing fetched for one user may be shown to the next
let owner = null;
subscribe(() => {
  const username = getSession()?.username ?? null;
  if (username !== owner) {
    owner = username;
    queryClient.removeQueries({ predicate: (query) => query.queryKey[0] !== 'config' });
  }
});

const get = (url, params) => async () => (await api.get(url, { params })).data;

/** Settings of this deployment: the currency, and whether money is for demonstration. */
export const useConfig = () =>
  useQuery({ queryKey: ['config'], queryFn: get('/api/config'), staleTime: Infinity });

/** Which of the self-service features this deployment has on. While unknown, each counts as on. */
export const useControls = () => {
  const controls = useConfig().data?.controls ?? {};
  return {
    freeze: controls.freeze !== false,
    ownLimits: controls.ownLimits !== false,
    notices: controls.notices !== false,
    insights: controls.insights !== false,
    // Opt-in: shown only when the deployment says the link to the Cashflow Platform is on
    integration: controls.integration === true,
  };
};

export const useBalances = () =>
  useQuery({ queryKey: ['balances'], queryFn: get('/api/dashboard/metrics') });

export const useTransactions = ({ page = 0, size = 10, type } = {}) => {
  const params = { page, size, type: type || undefined };
  return useQuery({
    queryKey: ['transactions', params],
    queryFn: get('/api/transactions', params),
    placeholderData: keepPreviousData,
  });
};

/** How much of the withdrawal limits has been used. */
export const useLimits = () =>
  useQuery({ queryKey: ['balances', 'limits'], queryFn: get('/api/limits') });

export const useActivity = ({ page, size, action }) =>
  useQuery({
    queryKey: ['activity', { page, size, action }],
    queryFn: get('/api/audit/events', { page, size, action: action || undefined }),
    placeholderData: keepPreviousData,
  });

/** Payments the bank refused. They moved nothing. */
export const useFailedPayments = ({ page = 0, size = 10 }, enabled) =>
  useQuery({
    queryKey: ['transactions', 'failed', { page, size }],
    queryFn: get('/api/transactions/failed', { page, size }),
    placeholderData: keepPreviousData,
    enabled,
  });

/** The user's fraud alerts. Asked again now and then: a sign-in elsewhere sends no live update. */
export const useAlerts = ({ page = 0, size = 20 } = {}, enabled = true) =>
  useQuery({
    queryKey: ['alerts', { page, size }],
    queryFn: get('/api/alerts', { page, size }),
    placeholderData: keepPreviousData,
    refetchInterval: 30_000,
    enabled,
  });

export const useSchedules = () => useQuery({ queryKey: ['schedules'], queryFn: get('/api/schedules') });

/** Transfers made three months running, offered as schedules. Only an offer. */
export const useSuggestions = () =>
  useQuery({ queryKey: ['schedules', 'suggestions'], queryFn: get('/api/schedules/suggestions') });

/** Whether payments are frozen on this account. */
export const useAccountControls = () =>
  useQuery({ queryKey: ['controls'], queryFn: get('/api/account/controls') });

/** Things to know that are not attacks: a payment coming up, a run that did not happen. */
export const useNotices = ({ page = 0, size = 20 } = {}, enabled = true) =>
  useQuery({
    queryKey: ['notices', { page, size }],
    queryFn: get('/api/notices', { page, size }),
    placeholderData: keepPreviousData,
    // A run being announced sends a live update, but one that arrives while offline does not
    refetchInterval: 60_000,
    enabled,
  });

/** One month of the person's own money; the month is like 2026-12. */
export const useMonthly = (month) =>
  useQuery({
    queryKey: ['insights', month],
    queryFn: get('/api/insights/monthly', { month }),
    placeholderData: keepPreviousData,
  });

/** Refetches everything a payment changes. */
export const refreshMoney = () =>
  Promise.all(['balances', 'transactions', 'alerts', 'notices', 'controls', 'insights', 'schedules']
    .map((key) => queryClient.invalidateQueries({ queryKey: [key] })));

/**
 * Posts a payment with an Idempotency-Key. When the outcome is unknown (no answer, or a
 * server error) the same request sent again keeps its key, so it cannot pay twice.
 */
export const usePaymentPost = () => {
  const unsettled = useRef(null);
  return async (url, body, approvalId) => {
    const request = url + JSON.stringify(body);
    if (unsettled.current?.request !== request) {
      unsettled.current = { request, key: crypto.randomUUID() };
    }
    try {
      const { data } = await api.post(url, body, {
        headers: {
          'Idempotency-Key': unsettled.current.key,
          ...(approvalId && { 'X-Approval': approvalId }),
        },
      });
      unsettled.current = null;
      return data;
    } catch (error) {
      const status = error.response?.status;
      if (status && status < 500) unsettled.current = null;
      throw error;
    }
  };
};
