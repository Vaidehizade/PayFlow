import { useState } from 'react';
import { askAssistantStream, submitAssistantFeedback } from '../api/client.js';

function newConversationId() {
  return crypto.randomUUID();
}

export default function AssistantPage() {
  const [conversationId, setConversationId] = useState(newConversationId);
  const [question, setQuestion] = useState('Why did my payment fail with a card decline?');
  const [transactionId, setTransactionId] = useState('');
  const [messages, setMessages] = useState([]); // [{role, text, meta, question, feedback}]
  const [error, setError] = useState(null);
  const [streaming, setStreaming] = useState(false);

  function startNewConversation() {
    setConversationId(newConversationId());
    setMessages([]);
    setError(null);
  }

  async function handleAsk(e) {
    e.preventDefault();
    setError(null);
    setStreaming(true);

    const askedQuestion = question;
    setMessages((prev) => [...prev, { role: 'user', text: askedQuestion }]);
    setMessages((prev) => [...prev, { role: 'assistant', text: '', meta: null, question: askedQuestion, feedback: null }]);

    try {
      await askAssistantStream(
        { question: askedQuestion, transactionId: transactionId.trim() || undefined, conversationId },
        {
          onMeta: (m) => updateLastAssistantMessage((msg) => ({ ...msg, meta: m })),
          onToken: (text) => updateLastAssistantMessage((msg) => ({ ...msg, text: msg.text + text })),
          onError: (message) => setError(message),
        },
      );
    } catch (err) {
      setError(err.message);
    } finally {
      setStreaming(false);
    }
  }

  function updateLastAssistantMessage(updater) {
    setMessages((prev) => {
      const next = [...prev];
      const lastIndex = next.length - 1;
      next[lastIndex] = updater(next[lastIndex]);
      return next;
    });
  }

  async function handleFeedback(index, helpful) {
    const message = messages[index];
    if (!message.meta?.questionId || message.feedback) return;
    setMessages((prev) => {
      const next = [...prev];
      next[index] = { ...next[index], feedback: helpful };
      return next;
    });
    try {
      await submitAssistantFeedback({ questionId: message.meta.questionId, question: message.question, helpful });
    } catch {
      // Feedback is a nice-to-have, not the primary flow — a failed submit shouldn't disrupt
      // the conversation, so the button just stays in its optimistically-updated state.
    }
  }

  return (
    <div className="card">
      <h2>
        Ask the payment assistant{' '}
        <button type="button" className="link-button" onClick={startNewConversation}>
          New conversation
        </button>
      </h2>
      <p className="muted">
        Grounded in PayFlow's failure runbooks — and, if you give it a real payment id, that
        transaction's actual live status. It will say "I don't know" rather than guess. Answers
        stream in token-by-token, and this conversation remembers earlier turns (try a follow-up
        like "what about insufficient funds instead?") until you start a new one.
      </p>

      {messages.length > 0 && (
        <div className="chat-transcript">
          {messages.map((m, i) => (
            <div key={i} className={`chat-bubble ${m.role}`}>
              <p className="answer">
                {m.text}
                {m.role === 'assistant' && streaming && i === messages.length - 1 && <span className="cursor">▍</span>}
              </p>
              {m.meta && (
                <>
                  <p className="sources">
                    grounded: {String(m.meta.grounded)} · confidence: {(m.meta.confidence ?? 0).toFixed(2)} ·
                    sources: {m.meta.sources?.length ? m.meta.sources.join(', ') : 'none'}
                    {m.meta.liveTransactionStatus && <> · live status: {m.meta.liveTransactionStatus}</>}
                  </p>
                  <div className="feedback-row">
                    <button
                      type="button"
                      className={`feedback-btn ${m.feedback === true ? 'active' : ''}`}
                      disabled={m.feedback !== null}
                      onClick={() => handleFeedback(i, true)}
                    >
                      👍 Helpful
                    </button>
                    <button
                      type="button"
                      className={`feedback-btn ${m.feedback === false ? 'active' : ''}`}
                      disabled={m.feedback !== null}
                      onClick={() => handleFeedback(i, false)}
                    >
                      👎 Not helpful
                    </button>
                    {m.feedback !== null && <span className="muted">thanks — recorded</span>}
                  </div>
                </>
              )}
            </div>
          ))}
        </div>
      )}

      <form className="inline" onSubmit={handleAsk} style={{ marginTop: 16 }}>
        <label style={{ gridColumn: '1 / -1' }}>
          Question
          <input value={question} onChange={(e) => setQuestion(e.target.value)} />
        </label>
        <label>
          Payment ID (optional)
          <input value={transactionId} onChange={(e) => setTransactionId(e.target.value)} placeholder="paste a payment id" />
        </label>
        <button className="primary" type="submit" disabled={streaming}>
          {streaming ? 'Thinking…' : 'Ask'}
        </button>
      </form>

      {error && <p className="error-text">{error}</p>}
    </div>
  );
}
