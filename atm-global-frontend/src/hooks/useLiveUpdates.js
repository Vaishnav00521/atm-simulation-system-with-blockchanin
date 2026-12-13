import { useEffect, useState } from 'react';
import { Client } from '@stomp/stompjs';
import { API_URL, refreshSession } from '../api/axiosClient';
import { getSession } from '../api/session';
import { queryClient, refreshMoney } from '../api/queries';

const refetchAll = () => {
  refreshMoney();
  queryClient.invalidateQueries({ queryKey: ['activity'] });
};

/** Listens for changes to the signed-in user's money, and for prices. Returns whether it is connected. */
export const useLiveUpdates = (signedIn) => {
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    if (!signedIn) return undefined;
    const client = new Client({
      brokerURL: `${API_URL.replace(/^http/, 'ws').replace(/\/+$/, '')}/ws`,
      reconnectDelay: 5000,
      beforeConnect: () => {
        client.connectHeaders = { Authorization: `Bearer ${getSession()?.token}` };
      },
      onConnect: () => {
        setConnected(true);
        client.subscribe('/user/queue/events', refetchAll);
        client.subscribe('/topic/prices', (message) => queryClient.setQueryData(['prices'], JSON.parse(message.body)));
        refetchAll(); // whatever happened while not connected
      },
      // Most often an expired access token; a new one is used on the next attempt
      onStompError: () => refreshSession(),
      onWebSocketClose: () => setConnected(false),
    });
    client.activate();
    return () => {
      client.deactivate();
    };
  }, [signedIn]);

  return connected;
};
