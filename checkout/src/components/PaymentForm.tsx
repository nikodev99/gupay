import { type SyntheticEvent, useEffect, useMemo, useState } from 'react'
import { CheckoutError, checkoutApi, safeRedirect } from '../api'
import { formatAmount, minutesLeft, nationalPart } from '../format'
import { failureMessage, t } from '../messages'
import type { Session } from '../types'
import { OperatorBadge } from './OperatorBadge'

interface Props {
    token: string
    session: Session
    onSession: (s: Session) => void
}

export function PaymentForm({ token, session, onSession }: Props) {
    const methods = session.methods
    const [method, setMethod] = useState<string | null>(methods.length === 1 ? methods[0]!.providerMethod : null)
    const [phone, setPhone] = useState(() => nationalPart(session.prefilledPhone, session.callingCode))
    const [guess, setGuess] = useState<string | null>(null)
    const [busy, setBusy] = useState(false)
    const [error, setError] = useState<string | null>(session.lastFailure ? failureMessage(session.lastFailure.code) : null)
    const [phoneError, setPhoneError] = useState<string | null>(null)
    const [now, setNow] = useState(() => Date.now())

    useEffect(() => {
        const id = window.setInterval(() => setNow(Date.now()), 30000)
        return () => window.clearInterval(id)
    }, [])

    const amount = formatAmount(session.amountMinor, session.currency, session.currencyExponent)
    const guessedName = useMemo(() => methods.find((m) => m.providerMethod === guess)?.displayName ?? null, [guess, methods])
    const digits = phone.replace(/\D/g, '')
    const fullNumber = (session.callingCode ? `+${session.callingCode}` : '') + digits

    async function lookup() {
        if (digits.length < 6 || methods.length < 2) return
        try {
            const result = await checkoutApi.lookupPhone(token, fullNumber)
            setGuess(result.predictedProviderMethod)
            if (result.predictedProviderMethod && !method) setMethod(result.predictedProviderMethod)
        } catch {
            setGuess(null) // the payer still chooses the operator
        }
    }

    async function submit(event: SyntheticEvent) {
        event.preventDefault()
        if (!method) return
        if (digits.length < 6) {
            setPhoneError(t.invalidPhone)
            return
        }
        setBusy(true)
        setError(null)
        setPhoneError(null)
        try {
            onSession(await checkoutApi.start(token, method, fullNumber))
        } catch (e) {
            const err = e instanceof CheckoutError ? e : new CheckoutError('other', null)
            if (err.kind === 'validation' && err.field === 'phoneNumber') setPhoneError(t.invalidPhone)
            else if (err.kind === 'rate_limited') setError(t.tooMany)
            else if (err.kind === 'network') setError(t.networkText)
            else if (err.kind === 'conflict') onSession(await checkoutApi.session(token))
            else setError(failureMessage(err.code))
        } finally {
            setBusy(false)
        }
    }

    async function cancel() {
        setBusy(true)
        try {
            const s = await checkoutApi.cancel(token)
            const target = safeRedirect(s.cancelUrl ?? s.returnUrl)
            if (target) window.location.assign(target)
            else onSession(s)
        } catch {
            setBusy(false)
        }
    }

    if (methods.length === 0) {
        return <section className="card"><p className="notice notice--warning">{t.noMethod}</p></section>
    }

    return (
        <form className="card form" onSubmit={submit} noValidate>
            <fieldset className="methods">
                <legend>{t.chooseMethod}</legend>
                {methods.map((m) => (
                    <label key={m.providerMethod} className={`method${method === m.providerMethod ? ' method--selected' : ''}`}>
                        <input
                            type="radio"
                            name="method"
                            value={m.providerMethod}
                            checked={method === m.providerMethod}
                            onChange={() => setMethod(m.providerMethod)}
                        />
                        <OperatorBadge method={m} />
                        <span className="method__name">{m.displayName}</span>
                        {m.availability === 'DELAYED' && <span className="tag tag--warning">{t.delayed}</span>}
                    </label>
                ))}
            </fieldset>

            <div className="field">
                <label htmlFor="phone">{t.phoneLabel}</label>
                <div className={`phone${phoneError ? ' phone--error' : ''}`}>
                    {session.callingCode && <span className="phone__prefix">+{session.callingCode}</span>}
                    <input
                        id="phone"
                        type="tel"
                        inputMode="tel"
                        autoComplete="tel-national"
                        placeholder="06 612 34 56"
                        value={phone}
                        onChange={(e) => {
                            setPhone(e.target.value)
                            setGuess(null)
                            setPhoneError(null)
                        }}
                        onBlur={lookup}
                        aria-describedby="phone-help"
                        aria-invalid={phoneError ? true : undefined}
                    />
                </div>
                <p id="phone-help" className={phoneError ? 'field__error' : 'field__help'}>
                    {phoneError ?? (guessedName ? t.operatorGuess(guessedName) : t.phoneHelp)}
                </p>
            </div>

            {error && <p className="notice notice--error" role="alert">{error}</p>}

            <button type="submit" className="button button--primary" disabled={!method || busy}>
                {busy ? t.paying : t.pay(amount)}
            </button>
            <div className="form__meta">
                <span>{t.attemptsLeft(session.attemptsRemaining)}</span>
                <span>{t.expiresIn(minutesLeft(session.expiresAt, now))}</span>
            </div>
            {(session.cancelUrl || session.returnUrl) && (
                <button type="button" className="button button--link" onClick={cancel} disabled={busy}>
                    {t.cancel}
                </button>
            )}
        </form>
    )
}
