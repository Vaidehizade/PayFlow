import { useState } from 'react';
import { createPayment, createRefund } from '../api/client.js';

const TEST_TOKENS = [
  { value: 'pm_card_visa', label: 'pm_card_visa (succeeds)' },
  { value: 'pm_card_declined', label: 'pm_card_declined' },
  { value: 'pm_card_insufficientfunds', label: 'pm_card_insufficientfunds' },
  { value: 'pm_card_fraud', label: 'pm_card_fraud' },
  { value: 'pm_card_currencymismatch', label: 'pm_card_currencymismatch' },
  { value: 'pm_card_duplicate', label: 'pm_card_duplicate' },
  { value: 'pm_card_timeout', label: 'pm_card_timeout (circuit breaker)' },
];

function remainingRefundable(payment) {
  return payment.amountMinor - (payment._refundedAmount || 0);
}

export default function PaymentsPage() {
  const [form, setForm] = useState({ customerId: 'cust_demo', amountMinor: 2500, currency: 'usd', paymentMethodToken: TEST_TOKENS[0].value });
  const [payments, setPayments] = useState([]);
  const [refundAmounts, setRefundAmounts] = useState({}); // { [paymentId]: string }
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [refundingId, setRefundingId] = useState(null);

  async function handleSubmit(e) {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      const payment = await createPayment({ ...form, amountMinor: Number(form.amountMinor) });
      setPayments((prev) => [payment, ...prev]);
    } catch (err) {
      setError(err.message);
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRefund(payment) {
    const amountMinor = Number(refundAmounts[payment.id] ?? remainingRefundable(payment));
    if (!amountMinor || amountMinor <= 0) {
      setError('Enter a refund amount greater than zero.');
      return;
    }
    setRefundingId(payment.id);
    setError(null);
    try {
      // The backend already enforces "can't exceed what's remaining" (see REF-03) — this UI
      // just exposes partial amounts instead of hardcoding the full balance every time.
      const refund = await createRefund({ paymentId: payment.id, amountMinor, reason: 'customer_request' });
      if (refund.status === 'SUCCEEDED') {
        setPayments((prev) =>
          prev.map((p) => (p.id === payment.id ? { ...p, _refundedAmount: (p._refundedAmount || 0) + amountMinor } : p)),
        );
        setRefundAmounts((prev) => ({ ...prev, [payment.id]: undefined }));
      } else {
        // The request succeeded (no exception) but the refund itself was denied or needs manual
        // reconciliation (FAILED / FAILED_COMPENSATED) — nothing to subtract, surface why.
        setError(`Refund not completed (${refund.status}): ${refund.failureMessage || 'see refund-service logs'}`);
      }
    } catch (err) {
      setError(err.message);
    } finally {
      setRefundingId(null);
    }
  }

  return (
    <>
      <div className="card">
        <h2>Create a sandbox payment</h2>
        <form className="inline" onSubmit={handleSubmit}>
          <label>
            Customer ID
            <input value={form.customerId} onChange={(e) => setForm({ ...form, customerId: e.target.value })} />
          </label>
          <label>
            Amount (minor units)
            <input type="number" value={form.amountMinor} onChange={(e) => setForm({ ...form, amountMinor: e.target.value })} />
          </label>
          <label>
            Currency
            <input value={form.currency} onChange={(e) => setForm({ ...form, currency: e.target.value })} />
          </label>
          <label>
            Test payment method
            <select value={form.paymentMethodToken} onChange={(e) => setForm({ ...form, paymentMethodToken: e.target.value })}>
              {TEST_TOKENS.map((t) => (
                <option key={t.value} value={t.value}>{t.label}</option>
              ))}
            </select>
          </label>
          <button className="primary" type="submit" disabled={submitting}>
            {submitting ? 'Charging…' : 'Charge'}
          </button>
        </form>
        {error && <p className="error-text">{error}</p>}
      </div>

      <div className="card">
        <h2>Recent payments (this session)</h2>
        {payments.length === 0 ? (
          <p className="muted">No payments yet — try one of the test tokens above.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Payment ID</th>
                <th>Amount</th>
                <th>Status</th>
                <th>Failure</th>
                <th>Refund</th>
              </tr>
            </thead>
            <tbody>
              {payments.map((p) => {
                const remaining = remainingRefundable(p);
                return (
                  <tr key={p.id}>
                    <td>{p.id}</td>
                    <td>
                      {p.amountMinor} {p.currency}
                      {p._refundedAmount > 0 && (
                        <div className="muted">refunded {p._refundedAmount} so far</div>
                      )}
                    </td>
                    <td><span className={`badge ${p.status}`}>{p.status}</span></td>
                    <td className="muted">{p.failureCode || '—'}</td>
                    <td>
                      {p.status === 'SUCCEEDED' && remaining > 0 ? (
                        <div className="refund-controls">
                          <input
                            type="number"
                            className="refund-amount-input"
                            min="1"
                            max={remaining}
                            placeholder={String(remaining)}
                            value={refundAmounts[p.id] ?? ''}
                            onChange={(e) => setRefundAmounts((prev) => ({ ...prev, [p.id]: e.target.value }))}
                          />
                          <button
                            className="primary"
                            disabled={refundingId === p.id}
                            onClick={() => handleRefund(p)}
                          >
                            {refundingId === p.id ? 'Refunding…' : `Refund (of ${remaining})`}
                          </button>
                        </div>
                      ) : p.status === 'SUCCEEDED' ? (
                        <span className="muted">fully refunded</span>
                      ) : null}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        )}
      </div>
    </>
  );
}
