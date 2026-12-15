import { keepPreviousData, useQuery } from '@tanstack/react-query';
import api from './axiosClient';
import { queryClient } from './queries';
import { approvalHeader } from '../hooks/useApproval';

/*
 * The link to the Cashflow Platform (docs/INTEGRATION.md). Every call is for the signed-in person's own
 * link; the server answers 404 for anyone else's. The paths are under /api/v1/integration.
 */
const BASE = '/api/v1/integration';

const get = (url, params) => async () => (await api.get(url, { params })).data;

/** The person's links, newest first. At most one is not disconnected. */
export const useLinks = () => useQuery({
  queryKey: ['integration', 'links'],
  queryFn: get(`${BASE}/links`),
  // A change arrives as a live message; this is for the one that does not (a missed message).
  // While a code waits to be entered, a little faster: that is when someone is watching.
  refetchInterval: (query) => (query.state.data?.some((link) => link.state === 'PENDING') ? 3_000 : 15_000),
});

/** The link that is in use, if there is one. */
export const currentLink = (links) => links?.find((link) => link.state !== 'DISCONNECTED') ?? null;

/** Events of a link, newest first. `live` asks again every few seconds, for the screen that shows them moving. */
export const useIntegrationEvents = ({ linkId, status, page = 0, size = 20, live = false }) => useQuery({
  queryKey: ['integration', 'events', { linkId, status, page, size }],
  queryFn: get(`${BASE}/events`, { linkId, status: status || undefined, page, size }),
  placeholderData: keepPreviousData,
  enabled: Boolean(linkId),
  refetchInterval: live ? 5_000 : false,
});

/** What the Cashflow Platform holds for the link, by day, week or month. */
export const useSeries = ({ linkId, from, to, bucket }) => useQuery({
  queryKey: ['integration', 'series', { linkId, from, to, bucket }],
  queryFn: get(`${BASE}/summary`, { linkId, from, to, bucket }),
  placeholderData: keepPreviousData,
  enabled: Boolean(linkId),
  retry: false,
});

export const refreshIntegration = () => queryClient.invalidateQueries({ queryKey: ['integration'] });

/** Starts a link: the person has agreed, and approved it. The answer holds the one-time code. */
export const createLink = async (scopes, approvalId) =>
  (await api.post(`${BASE}/links`, { scopes, consentVersion: CONSENT_VERSION }, approvalHeader(approvalId))).data;

export const setPaused = async (linkId, paused) =>
  (await api.patch(`${BASE}/links/${linkId}`, { paused })).data;

export const disconnect = async (linkId) => api.delete(`${BASE}/links/${linkId}`);

export const retryEvent = async (eventId) => (await api.post(`${BASE}/events/${eventId}/retry`)).data;

/** Changes with the wording of the consent text, so that the bank knows which text was agreed to. */
export const CONSENT_VERSION = '2026-12';
