import { useEffect, useRef, useState } from 'react';
import { getAuthToken } from '../api/client.js';

const STREAM_BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api') + '/notifications/stream';

/**
 * Subscribes to the platform's live event feed via Server-Sent Events. This is what makes the
 * dashboard genuinely real-time rather than just "shows what this tab did": the feed includes
 * events caused by ANY origin — curl, the MCP server, another browser tab — not just this one.
 */
export function useLiveEvents(maxEvents = 50) {
  const [events, setEvents] = useState([]);
  const [connected, setConnected] = useState(false);
  const sourceRef = useRef(null);

  useEffect(() => {
    // EventSource can't set an Authorization header at all, so the token travels as a query
    // param here instead — see JwtAuthenticationFilter's query-param fallback on the gateway.
    const token = getAuthToken();
    const url = token ? `${STREAM_BASE_URL}?token=${encodeURIComponent(token)}` : STREAM_BASE_URL;
    const source = new EventSource(url);
    sourceRef.current = source;

    source.addEventListener('connected', () => setConnected(true));

    source.addEventListener('notification', (e) => {
      const payload = JSON.parse(e.data);
      setEvents((prev) => [{ ...payload, id: crypto.randomUUID() }, ...prev].slice(0, maxEvents));
    });

    source.onerror = () => {
      setConnected(false);
      // EventSource retries the connection on its own; nothing to do here beyond reflecting
      // the state — closing it ourselves would stop that automatic retry.
    };

    return () => source.close();
  }, [maxEvents]);

  return { events, connected };
}
