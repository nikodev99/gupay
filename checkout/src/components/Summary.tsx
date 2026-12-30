import { formatAmount } from '../format'
import { t } from '../messages'
import type { Session } from '../types'

export function Summary({ session }: { session: Session }) {
    return (
        <section className="card summary" aria-label="Récapitulatif">
            <div className="summary__merchant">
                <span className="summary__label">{t.payTo}</span>
                <strong>{session.merchantName}</strong>
            </div>
            <p className="summary__description">{session.description}</p>
            <p className="summary__amount">{formatAmount(session.amountMinor, session.currency, session.currencyExponent)}</p>
            <p className="summary__reference">
                {t.reference} <span className="mono">{session.reference}</span>
            </p>
        </section>
    )
}
