import { useState } from 'react';
import PaymentsPage from './pages/PaymentsPage.jsx';
import AssistantPage from './pages/AssistantPage.jsx';
import LiveActivityFeed from './components/LiveActivityFeed.jsx';
import LoginPage from './pages/LoginPage.jsx';
import { getAuthToken, setAuthToken } from './api/client.js';

export default function App() {
  const [tab, setTab] = useState('payments');
  const [loggedIn, setLoggedIn] = useState(() => Boolean(getAuthToken()));

  if (!loggedIn) {
    return <LoginPage onLoggedIn={() => setLoggedIn(true)} />;
  }

  function handleLogout() {
    setAuthToken(null);
    setLoggedIn(false);
  }

  return (
    <div className="app">
      <header>
        <h1>PayFlow</h1>
        <span className="muted">AI-assisted payments platform — sandbox demo</span>
        <button className="link-button" style={{ marginLeft: 'auto' }} onClick={handleLogout}>
          Log out
        </button>
      </header>

      <div className="tabs">
        <button className={tab === 'payments' ? 'active' : ''} onClick={() => setTab('payments')}>
          Payments
        </button>
        <button className={tab === 'assistant' ? 'active' : ''} onClick={() => setTab('assistant')}>
          Ask the assistant
        </button>
        <button className={tab === 'live' ? 'active' : ''} onClick={() => setTab('live')}>
          Live activity
        </button>
      </div>

      {tab === 'payments' && <PaymentsPage />}
      {tab === 'assistant' && <AssistantPage />}
      {tab === 'live' && <LiveActivityFeed />}
    </div>
  );
}
