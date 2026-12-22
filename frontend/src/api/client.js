const BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api';
const TOKEN_STORAGE_KEY = 'payflow_token';

// A plain module-level variable, backed by localStorage so a page refresh doesn't force a
// re-login. Every exported call below goes through request() or reads getToken() directly, so
// there is exactly one place that knows how the token is carried.
let authToken = null;
try {
  authToken = localStorage.getItem(TOKEN_STORAGE_KEY);
} catch {
  // Private browsing / storage disabled — fall back to in-memory only for this session.
}

export function setAuthToken(token) {
  authToken = token;
  try {
    if (token) localStorage.setItem(TOKEN_STORAGE_KEY, token);
    else localStorage.removeItem(TOKEN_STORAGE_KEY);
  } catch {
    // Ignore — in-memory token still works for the current page load.
  }
}

export function getAuthToken() {
  return authToken;
}

export function login(username, password) {
  return request('/auth/login', {
    method: 'POST',
    skipAuth: true,
    body: JSON.stringify({ username, password }),
  });
}

async function request(path, options = {}) {
  const { skipAuth, ...rest } = options;
  const response = await fetch(`${BASE_URL}${path}`, {
    ...rest,
    headers: {
      'Content-Type': 'application/json',
      ...(skipAuth || !authToken ? {} : { Authorization: `Bearer ${authToken}` }),
      ...options.headers,
    },
  });
  const text = await response.text();
  const body = text ? JSON.parse(text) : null;

  // payment-initiation-service and refund-service both return HTTP 422 for a request that was
  // processed successfully but resulted in a business decline (card declined, refund denied,
  // amount exceeds what's refundable, etc.) — the request itself succeeded; the outcome just
  // wasn't a success, and the body is a normal PaymentResponse/RefundResponse (it has an `id`
  // and a domain `status` STRING like "FAILED"). Don't confuse that with a real error: common's
  // ApiError shape also happens to have a field literally named `status`, but there it's the
  // HTTP status code as a NUMBER, and there's no `id` — hence checking both.
  const isDeclinedOutcome = body && typeof body.id !== 'undefined' && typeof body.status === 'string';

  if (!response.ok && !isDeclinedOutcome) {
    const message = body?.message || `Request to ${path} failed with ${response.status}`;
    const error = new Error(message);
    error.status = response.status;
    error.body = body;
    throw error;
  }
  return body;
}

export function createPayment(payload) {
  return request('/payments', {
    method: 'POST',
    headers: { 'Idempotency-Key': crypto.randomUUID() },
    body: JSON.stringify(payload),
  });
}

export function getPayment(id) {
  return request(`/payments/${id}`);
}

export function createRefund(payload) {
  return request('/refunds', {
    method: 'POST',
    headers: { 'Idempotency-Key': crypto.randomUUID() },
    body: JSON.stringify(payload),
  });
}

export function askAssistant(payload) {
  return request('/assistant/ask', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

/**
 * Streaming variant of askAssistant. Not EventSource (it can't send a POST body) — reads the
 * response body as a raw byte stream and parses the SSE wire format itself. Each parsed frame's
 * `data:` line is one JSON object: {"type":"meta",...} once up front, then {"type":"token",...}
 * per chunk, or {"type":"error",...} if generation fails after grounding already succeeded.
 */
export async function askAssistantStream(payload, { onMeta, onToken, onError }) {
  const response = await fetch(`${BASE_URL}/assistant/ask/stream`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      ...(authToken ? { Authorization: `Bearer ${authToken}` } : {}),
    },
    body: JSON.stringify(payload),
  });
  if (!response.ok || !response.body) {
    throw new Error(`Request to /assistant/ask/stream failed with ${response.status}`);
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });

    let boundary;
    while ((boundary = buffer.indexOf('\n\n')) !== -1) {
      const rawFrame = buffer.slice(0, boundary);
      buffer = buffer.slice(boundary + 2);

      const dataLine = rawFrame.split('\n').find((line) => line.startsWith('data:'));
      if (!dataLine) continue;
      const event = JSON.parse(dataLine.slice(5).trim());

      if (event.type === 'meta') onMeta(event);
      else if (event.type === 'token') onToken(event.text);
      else if (event.type === 'error') onError(event.text);
    }
  }
}

export function getNotifications(recipientId) {
  return request(`/notifications/${recipientId}`);
}

export function submitAssistantFeedback(payload) {
  return request('/assistant/feedback', {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}
