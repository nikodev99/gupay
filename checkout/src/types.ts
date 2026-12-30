/** Shapes of the GU Pay checkout API (server: CheckoutApi). Amounts are integers in minor units. */

export type SessionStatus =
    | 'CREATED'
    | 'REQUIRES_CUSTOMER_ACTION'
    | 'PENDING'
    | 'SUCCEEDED'
    | 'FAILED'
    | 'EXPIRED'
    | 'CANCELLED'
    | 'REFUND_PENDING'
    | 'PARTIALLY_REFUNDED'
    | 'REFUNDED'

export type AttemptStatus =
    | 'CREATED'
    | 'SUBMITTED'
    | 'PROCESSING'
    | 'IN_RECONCILIATION'
    | 'UNKNOWN'
    | 'NEEDS_ATTENTION'
    | 'SUCCEEDED'
    | 'FAILED'

export interface Method {
    providerMethod: string
    displayName: string
    logoUrl: string | null
    availability: 'OPERATIONAL' | 'DELAYED' | 'CLOSED'
}

export interface Attempt {
    status: AttemptStatus
    providerMethod: string
    providerName: string
    phoneMasked: string
    instructionsFr: string[]
    instructionsEn: string[]
    submittedAt: string | null
}

export interface Session {
    status: SessionStatus
    merchantName: string
    reference: string
    description: string
    amountMinor: number
    currency: string
    currencyExponent: number
    expiresAt: string
    attemptsRemaining: number
    callingCode: string | null
    prefilledPhone: string | null
    methods: Method[]
    attempt: Attempt | null
    lastFailure: { code: string } | null
    returnUrl: string | null
    cancelUrl: string | null
}

export interface PhoneLookupResult {
    phoneNumber: string
    predictedProviderMethod: string | null
}

/** What the page shows, derived from the server status only. */
export type View = 'form' | 'waiting' | 'paid' | 'failed' | 'expired' | 'cancelled'

export function viewOf(session: Session): View {
    switch (session.status) {
        case 'CREATED':
            return 'form'
        case 'REQUIRES_CUSTOMER_ACTION':
        case 'PENDING':
            return 'waiting'
        case 'SUCCEEDED':
        case 'REFUND_PENDING':
        case 'PARTIALLY_REFUNDED':
        case 'REFUNDED':
            return 'paid'
        case 'FAILED':
            return 'failed'
        case 'EXPIRED':
            return 'expired'
        case 'CANCELLED':
            return 'cancelled'
    }
}
