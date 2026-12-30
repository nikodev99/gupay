import axios, { AxiosError } from 'axios'
import type { PhoneLookupResult, Session } from './types'

/** Errors of the checkout API, already worded for the page. */
export class CheckoutError extends Error {
    constructor(
        readonly kind: 'not_found' | 'network' | 'conflict' | 'validation' | 'rate_limited' | 'other',
        readonly code: string | null,
        readonly field: string | null = null,
    ) {
        super(code ?? kind)
    }
}

const http = axios.create({ baseURL: '/checkout-api/v1', timeout: 30000, headers: { Accept: 'application/json' } })

http.interceptors.response.use(undefined, (error: AxiosError<{ code?: string; errors?: { field: string }[] }>) => {
    if (!error.response) return Promise.reject(new CheckoutError('network', null))
    const { status, data } = error.response
    const code = data?.code ?? null
    if (status === 404) return Promise.reject(new CheckoutError('not_found', code))
    if (status === 409) return Promise.reject(new CheckoutError('conflict', code))
    if (status === 422) return Promise.reject(new CheckoutError('validation', code, data?.errors?.[0]?.field ?? null))
    if (status === 429) return Promise.reject(new CheckoutError('rate_limited', code))
    return Promise.reject(new CheckoutError('other', code))
})

const path = (token: string) => `/sessions/${encodeURIComponent(token)}`

export const checkoutApi = {
    session: (token: string) => http.get<Session>(path(token)).then((r) => r.data),
    lookupPhone: (token: string, phoneNumber: string) =>
        http.post<PhoneLookupResult>(`${path(token)}/phone-lookup`, { phoneNumber }).then((r) => r.data),
    start: (token: string, providerMethod: string, phoneNumber: string) =>
        http.post<Session>(`${path(token)}/attempts`, { providerMethod, phoneNumber }).then((r) => r.data),
    cancel: (token: string) => http.post<Session>(`${path(token)}/cancel`).then((r) => r.data),
}

/** Token from /checkout/{token}; nothing else in the URL is trusted. */
export function tokenFromLocation(pathname: string): string | null {
    const match = /^\/checkout\/([A-Za-z0-9_-]{40,60})\/?$/.exec(pathname)
    return match?.[1] ?? null
}

/** Only absolute http(s) URLs given by the server (checked there against the application's origins). */
export function safeRedirect(url: string | null): string | null {
    if (!url) return null
    try {
        const parsed = new URL(url)
        return parsed.protocol === 'https:' || parsed.protocol === 'http:' ? parsed.toString() : null
    } catch {
        return null
    }
}
