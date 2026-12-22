import { useLiveEvents } from '../hooks/useLiveEvents.js';

export default function LiveActivityFeed() {
  const { events, connected } = useLiveEvents();

  return (
    <div className="card">
      <h2>
        Live activity{' '}
        <span className={`dot ${connected ? 'dot-live' : 'dot-off'}`} title={connected ? 'connected' : 'reconnecting…'} />
      </h2>
      <p className="muted">
        Pushed over SSE the instant each event's database transaction commits — from any
        origin, not just this tab. Try it: create a payment via curl in another terminal and
        watch it show up here with no refresh.
      </p>
      {events.length === 0 ? (
        <p className="muted">Waiting for events…</p>
      ) : (
        <ul className="feed">
          {events.map((e) => (
            <li key={e.id}>
              <span className={`badge-channel ${e.channel}`}>{e.channel}</span>
              <span className="feed-text">{e.message}</span>
              <span className="feed-time">{new Date(e.occurredAt).toLocaleTimeString()}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
