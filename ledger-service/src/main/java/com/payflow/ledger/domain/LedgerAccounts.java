package com.payflow.ledger.domain;

/**
 * Account ids are just strings (no account-master table to seed/maintain) — fine for a portfolio
 * scale ledger. A production system would back these with a real chart-of-accounts table.
 */
public final class LedgerAccounts {

    public static final String CASH = "CASH";

    public static String merchantReceivable(String customerId) {
        return "MERCHANT_RECEIVABLE:" + customerId;
    }

    private LedgerAccounts() {
    }
}
