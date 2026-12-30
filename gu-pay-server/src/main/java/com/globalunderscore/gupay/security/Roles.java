package com.globalunderscore.gupay.security;

import java.util.Set;

/**
 * GU Pay admin roles and the @PreAuthorize expressions used on every admin endpoint (the UI hiding a button is never
 * the protection).
 *
 * <pre>
 * SUPER_ADMIN  configuration, credentials, endpoints, manual resolutions (approval), everything below
 * FINANCE      financial data, refunds (request/approve), reconciliation, settlements, statements, exports
 * SUPPORT      transactions and webhook deliveries (replay); no refund, no personal phone search, no secrets
 * AUDITOR      read-only: records, reports, exports, audit log
 * </pre>
 */
public final class Roles {

    public static final String SUPER_ADMIN = "SUPER_ADMIN";
    public static final String FINANCE = "FINANCE";
    public static final String SUPPORT = "SUPPORT";
    public static final String AUDITOR = "AUDITOR";
    public static final Set<String> ALL = Set.of(SUPER_ADMIN, FINANCE, SUPPORT, AUDITOR);

    public static final String VIEW = "hasAnyRole('SUPER_ADMIN','FINANCE','SUPPORT','AUDITOR')";
    public static final String FINANCIAL_VIEW = "hasAnyRole('SUPER_ADMIN','FINANCE','AUDITOR')";
    public static final String FINANCE_ACTION = "hasAnyRole('SUPER_ADMIN','FINANCE')";
    public static final String PERSONAL_DATA = "hasAnyRole('SUPER_ADMIN','FINANCE')";
    public static final String REPLAY = "hasAnyRole('SUPER_ADMIN','FINANCE','SUPPORT')";
    public static final String CONFIGURATION = "hasRole('SUPER_ADMIN')";
    public static final String AUDIT_LOG = "hasAnyRole('SUPER_ADMIN','AUDITOR')";

    private Roles() {
    }
}
