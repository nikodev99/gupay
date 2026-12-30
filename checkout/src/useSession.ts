import { useCallback, useEffect, useRef, useState } from 'react'
import { CheckoutError, checkoutApi } from './api'
import { type Session, viewOf } from './types'

/**
 * Loads the session and, while the payer approves on the phone, refreshes it every 3 s (the server checks the
 * provider when needed). Polling pauses while the tab is hidden and stops once the status is final.
 */
export function useSession(token: string | null) {
    const [session, setSession] = useState<Session | null>(null)
    const [error, setError] = useState<CheckoutError | null>(null)
    const timer = useRef<number | null>(null)

    const load = useCallback(async () => {
        if (!token) return
        try {
            setSession(await checkoutApi.session(token))
            setError(null)
        } catch (e) {
            setError(e instanceof CheckoutError ? e : new CheckoutError('other', null))
        }
    }, [token])

    useEffect(() => {
        void load()
    }, [load])

    const waiting = session !== null && viewOf(session) === 'waiting'
    useEffect(() => {
        if (!waiting) return
        const tick = () => {
            if (document.visibilityState === 'visible') void load()
        }
        timer.current = window.setInterval(tick, 3000)
        document.addEventListener('visibilitychange', tick)
        return () => {
            if (timer.current !== null) window.clearInterval(timer.current)
            document.removeEventListener('visibilitychange', tick)
        }
    }, [waiting, load])

    return { session, setSession, error, setError, reload: load }
}
