import type { ReactNode } from 'react'
import { t } from '../messages'
import logoUrl from '../assets/gupay-logo.png'

export function Shell({ children }: { children: ReactNode }) {
    return (
        <div className="shell">
            <header className="shell__header">
                <img className="shell__logo" src={logoUrl} alt="GU Pay" width={83} height={32} />
                <span className="shell__secure">
          <svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true">
            <path fill="currentColor" d="M12 2a5 5 0 0 0-5 5v3H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8a2 2 0 0 0-2-2h-1V7a5 5 0 0 0-5-5Zm-3 8V7a3 3 0 1 1 6 0v3H9Z" />
          </svg>
                    {t.title}
        </span>
            </header>
            <main className="shell__main">{children}</main>
            <footer className="shell__footer">{t.secured}</footer>
        </div>
    )
}
