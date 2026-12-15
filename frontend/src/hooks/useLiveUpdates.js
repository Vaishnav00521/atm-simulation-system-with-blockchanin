import { useEffect, useState } from 'react';
import { Client } from '@stomp/stompjs';
import { refreshSession } from '../api/axiosClient';
import { getSession } from '../api/session';
import { queryClient, refreshMoney } from '../api/queries';
import { refreshIntegration } from '../api/integration';

const refetchAll = () => {
  refreshMoney();
  queryClient.invalidateQueries({ queryKey: ['activity'] });
};

const host = window.location.hostname;
// The socket goes through the same server as the page locally. A hosted site's rewrite does not
// carry WebSockets, so there it goes to the API directly, signed in by the access token
const SOCKET_URL = import.meta.env.VITE_WS_URL
  || (host === 'localhost' || host === '127.0.0.1'
    ? `${window.location.protocol === 'https:' ? 'wss' : 'ws'}://${window.location.host}/ws`
    : 'wss://global-atm-backend.onrender.com/ws');

/** Listens for changes to the signed-in user's money. Returns whether it is connected. */
export const useLiveUpdates = (signedIn) => {
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    if (!signedIn) return undefined;
    const client = new Client({
      brokerURL: SOCKET_URL,
      reconnectDelay: 5000,
      beforeConnect: () => {
        client.connectHeaders = { Authorization: `Bearer ${getSession()?.token}` };
      },
      onConnect: () => {
        setConnected(true);
        client.subscribe('/user/queue/events', (message) => {
          // A change to the link or its events carries no amounts; the screen asks the API what it now shows
          let type;
          try {
            type = JSON.parse(message.body).type;
          } catch {
            type = undefined;
          }
          if (type === 'INTEGRATION') refreshIntegration();
          else refetchAll();
        });
        refetchAll(); // whatever happened while not connected
        refreshIntegration();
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
