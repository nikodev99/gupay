import { safeRedirect } from '../api'
import { formatAmount } from '../format'
import { failureMessage, t } from '../messages'
import type { Session } from '../types'

interface Props {
    tone: 'success' | 'error' | 'neutral'
    title: string
    text?: string
    session?: Session
    failure?: string | null
    backUrl: string | null
    actionLabel?: string
    onAction?: () => void
}

export function Result({ tone, title, text, session, failure, backUrl, actionLabel, onAction }: Props) {
    const target = safeRedirect(backUrl)
    const body =
        text ?? (session ? t.paidText(formatAmount(session.amountMinor, session.currency, session.currencyExponent), session.merchantName) : '')
    return (
        <section className={`card result result--${tone}`} aria-live="polite">
            <div className="result__icon" aria-hidden="true">
                {tone === 'success' ? (
                    <svg viewBox="0 0 24 24" width="30" height="30"><path fill="currentColor" d="M9.5 16.2 5.3 12l-1.4 1.4 5.6 5.6L20.1 8.4 18.7 7z" /></svg>
                ) : tone === 'error' ? (
                    <svg viewBox="0 0 24 24" width="30" height="30"><path fill="currentColor" d="M18.3 5.7 12 12l6.3 6.3-1.4 1.4L10.6 13.4 4.3 19.7 2.9 18.3 9.2 12 2.9 5.7l1.4-1.4 6.3 6.3 6.3-6.3z" /></svg>
                ) : (
                    <svg viewBox="0 0 24 24" width="30" height="30"><path fill="currentColor" d="M11 7h2v6h-2zm0 8h2v2h-2zm1-13a10 10 0 1 0 0 20 10 10 0 0 0 0-20Z" /></svg>
                )}
            </div>
            <h1 className="result__title">{title}</h1>
            <p>{body}</p>
            {failure && <p className="notice notice--error">{failureMessage(failure)}</p>}
            {onAction && actionLabel && (
                <button type="button" className="button button--primary" onClick={onAction}>
                    {actionLabel}
                </button>
            )}
            {target && (
                <a className="button button--primary" href={target} rel="noreferrer">
                    {t.back}
                </a>
            )}
        </section>
    )
}
