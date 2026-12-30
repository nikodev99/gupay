import type { Method } from '../types'

/** Logo given by the provider when there is one, otherwise neutral initials (no logo is bundled here). */
export function OperatorBadge({ method }: { method: Pick<Method, 'displayName' | 'logoUrl' | 'providerMethod'> }) {
    if (method.logoUrl) {
        return <img className="operator-badge" src={method.logoUrl} alt="" width={36} height={36} referrerPolicy="no-referrer" />
    }
    const initials = (method.displayName.split(/\s+/)[0] ?? '').slice(0, 3).toUpperCase()
    return (
        <span className="operator-badge operator-badge--text" aria-hidden="true">
      {initials}
    </span>
    )
}
