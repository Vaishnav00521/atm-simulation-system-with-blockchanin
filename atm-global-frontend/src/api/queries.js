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

/** Settings of this deployment: network, contract, explorer. */
export const useConfig = () =>
  useQuery({ queryKey: ['config'], queryFn: get('/api/config'), staleTime: Infinity });

export const useBalances = () =>
  useQuery({ queryKey: ['balances'], queryFn: get('/api/dashboard/metrics') });

export const useTransactions = ({ page = 0, size = 10, currency, type } = {}) => {
  const params = { page, size, currency: currency || undefined, type: type || undefined };
  return useQuery({
    queryKey: ['transactions', params],
    queryFn: get('/api/transactions', params),
    placeholderData: keepPreviousData,
  });
};

/** ETH in USD, EUR and INR, with when it was fetched (0 while there is no price). */
export const usePrices = () =>
  useQuery({ queryKey: ['prices'], queryFn: get('/api/prices/eth'), refetchInterval: 60_000 });

/** How much of the withdrawal limits has been used. */
export const useLimits = () =>
  useQuery({ queryKey: ['balances', 'limits'], queryFn: get('/api/prices/velocity') });

export const useActivity = ({ page, size, action }) =>
  useQuery({
    queryKey: ['activity', { page, size, action }],
    queryFn: get('/api/audit/events', { page, size, action: action || undefined }),
    placeholderData: keepPreviousData,
  });

export const useSchedules = () => useQuery({ queryKey: ['schedules'], queryFn: get('/api/schedules') });

export const useWallet = () => useQuery({ queryKey: ['wallet'], queryFn: get('/api/wallet') });

const FINISHED = ['CONFIRMED', 'FAILED'];

/** On-chain withdrawals; polled while any of them is still on its way. */
export const useWithdrawals = () =>
  useQuery({
    queryKey: ['withdrawals'],
    queryFn: get('/api/chain/withdrawals'),
    refetchInterval: (query) =>
      query.state.data?.some((withdrawal) => !FINISHED.includes(withdrawal.status)) ? 4000 : false,
  });

/** Refetches everything a payment changes. */
export const refreshMoney = () =>
  Promise.all(['balances', 'transactions', 'withdrawals']
    .map((key) => queryClient.invalidateQueries({ queryKey: [key] })));

/**
 * Posts a payment with an Idempotency-Key. When the outcome is unknown (no answer, or a
 * server error) the same request sent again keeps its key, so it cannot pay twice.
 */
export const usePaymentPost = () => {
  const unsettled = useRef(null);
  return async (url, body) => {
    const request = url + JSON.stringify(body);
    if (unsettled.current?.request !== request) {
      unsettled.current = { request, key: crypto.randomUUID() };
    }
    try {
      const { data } = await api.post(url, body, {
        headers: { 'Idempotency-Key': unsettled.current.key },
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
