/** Formatting for French-speaking payers (Congo): "15 000 FCFA", narrow no-break spaces, no floating point. */

const CURRENCY_LABEL: Record<string, string> = { XAF: 'FCFA', XOF: 'FCFA' }

export function formatAmount(minor: number, currency: string, exponent: number): string {
    const negative = minor < 0
    const digits = Math.abs(minor).toString().padStart(exponent + 1, '0')
    const units = exponent === 0 ? digits : digits.slice(0, -exponent)
    const decimals = exponent === 0 ? '' : ',' + digits.slice(-exponent)
    const grouped = units.replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f')
    const label = CURRENCY_LABEL[currency] ?? currency
    return `${negative ? '−' : ''}${grouped}${decimals}\u00a0${label}`
}

/** "06 612 34 56" style grouping of a national number, for display only. */
export function groupPhone(national: string): string {
    const digits = national.replace(/\D/g, '')
    return digits.replace(/(\d{2})(?=\d)/g, '$1 ').trim()
}

/** National part typed by the payer, without the country calling code the page already shows. */
export function nationalPart(msisdn: string | null, callingCode: string | null): string {
    if (!msisdn) return ''
    const digits = msisdn.replace(/\D/g, '')
    return callingCode && digits.startsWith(callingCode) && digits.length > callingCode.length + 6
        ? digits.slice(callingCode.length)
        : digits
}

export function minutesLeft(expiresAt: string, now: number): number {
    return Math.max(0, Math.ceil((new Date(expiresAt).getTime() - now) / 60000))
}
