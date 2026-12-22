import { useState } from 'react';
import { login, setAuthToken } from '../api/client.js';

export default function LoginPage({ onLoggedIn }) {
  const [username, setUsername] = useState('demo');
  const [password, setPassword] = useState('demo123');
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(e) {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      const { token } = await login(username, password);
      setAuthToken(token);
      onLoggedIn();
    } catch (err) {
      setError('Invalid username or password.');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="app">
      <header>
        <h1>PayFlow</h1>
        <span className="muted">AI-assisted payments platform — sandbox demo</span>
      </header>
      <div className="card" style={{ maxWidth: 360 }}>
        <h2>Sign in</h2>
        <form className="inline" onSubmit={handleSubmit} style={{ gridTemplateColumns: '1fr' }}>
          <label>
            Username
            <input value={username} onChange={(e) => setUsername(e.target.value)} autoFocus />
          </label>
          <label>
            Password
            <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} />
          </label>
          <button className="primary" type="submit" disabled={submitting}>
            {submitting ? 'Signing in…' : 'Sign in'}
          </button>
        </form>
        {error && <p className="error-text">{error}</p>}
        <p className="muted" style={{ marginTop: 12 }}>
          Demo credentials are pre-filled — this sandbox has one hardcoded user, not a real identity provider.
        </p>
      </div>
    </div>
  );
}
