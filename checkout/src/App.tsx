import { tokenFromLocation } from './api'
import { PaymentForm } from './components/PaymentForm'
import { Result } from './components/Result'
import { Shell } from './components/Shell'
import { Summary } from './components/Summary'
import { Waiting } from './components/Waiting'
import { t } from './messages'
import { viewOf } from './types'
import { useSession } from './useSession'

export function App() {
  const token = tokenFromLocation(window.location.pathname)
  const { session, setSession, error, reload } = useSession(token)

  if (!token || error?.kind === 'not_found') {
    return (
        <Shell>
          <Result tone="neutral" title={t.notFoundTitle} text={t.notFoundText} backUrl={null} />
        </Shell>
    )
  }
  if (!session) {
    return (
        <Shell>
          {error ? (
              <Result tone="neutral" title={t.networkTitle} text={t.networkText} backUrl={null} actionLabel={t.retry} onAction={reload} />
          ) : (
              <div className="card card--loading" aria-busy="true" aria-label="Chargement" />
          )}
        </Shell>
    )
  }

  const view = viewOf(session)
  return (
      <Shell>
        <Summary session={session} />
        {view === 'form' && <PaymentForm token={token} session={session} onSession={setSession} />}
        {view === 'waiting' && <Waiting session={session} />}
        {view === 'paid' && <Result tone="success" title={t.paidTitle} session={session} backUrl={session.returnUrl} />}
        {view === 'failed' && (
            <Result tone="error" title={t.failedTitle} text={t.failedText} failure={session.lastFailure?.code} backUrl={session.cancelUrl ?? session.returnUrl} />
        )}
        {view === 'expired' && <Result tone="neutral" title={t.expiredTitle} text={t.expiredText} backUrl={session.cancelUrl ?? session.returnUrl} />}
        {view === 'cancelled' && <Result tone="neutral" title={t.cancelledTitle} text={t.cancelledText} backUrl={session.cancelUrl ?? session.returnUrl} />}
      </Shell>
  )
}
