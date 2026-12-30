import { useEffect, useState } from 'react'
import { t } from '../messages'
import type { Session } from '../types'

/** Pending: the payer approves on the phone. Only the server status moves the page forward. */
export function Waiting({ session }: { session: Session }) {
    const attempt = session.attempt
    const [seconds, setSeconds] = useState(0)
    useEffect(() => {
        const id = window.setInterval(() => setSeconds((s) => s + 1), 1000)
        return () => window.clearInterval(id)
    }, [])
    const checking = attempt && attempt.status !== 'SUBMITTED'
    const steps = attempt?.instructionsFr.length ? attempt.instructionsFr : attempt?.instructionsEn ?? []

    return (
        <section className="card waiting" aria-live="polite">
            <div className="waiting__pulse" aria-hidden="true">
                <svg viewBox="0 0 24 24" width="28" height="28">
                    <path fill="currentColor" d="M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2Zm0 3v13h10V5H7Zm5 14.5a1 1 0 1 0 0 2 1 1 0 0 0 0-2Z" />
                </svg>
            </div>
            <h1 className="waiting__title">{t.waitingTitle}</h1>
            {attempt && <p>{t.waitingSent(attempt.phoneMasked, attempt.providerName)}</p>}
            <p className="notice notice--info">{t.waitingPin}</p>
            {checking && <p className="waiting__checking">{t.waitingChecking}</p>}
            {seconds >= 45 && steps.length > 0 && (
                <div className="waiting__help">
                    <p>{t.waitingLong}</p>
                    <ol>
                        {steps.map((s, i) => (
                            <li key={i}>{s}</li>
                        ))}
                    </ol>
                </div>
            )}
            <p className="waiting__keep">{t.waitingKeep}</p>
            <div className="progress" role="progressbar" aria-label="En attente de confirmation" />
        </section>
    )
}
