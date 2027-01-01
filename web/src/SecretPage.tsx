import { useCallback, useEffect, useState } from 'react'
import { endSecretSession, frameMode, makerUrl } from './secretLink.ts'
import type { Route } from './secretLink.ts'

type ReaderRoute = Extract<Route, { kind: 'reader' }>
const expiryFormat = new Intl.DateTimeFormat('ko-KR', {
  month: 'long',
  day: 'numeric',
  hour: 'numeric',
  minute: '2-digit',
})

export function InvalidSecretPage() {
  return (
    <main className="reader-fallback">
      <h1>Secret Page를 열 수 없어요</h1>
      <p>QR을 다시 스캔하거나 제작자에게 주소를 확인해 주세요.</p>
      <a className="button button-primary" href={makerUrl()}>Secret QR 홈</a>
    </main>
  )
}

export default function SecretPage({ target, expiresAt }: ReaderRoute) {
  const [expired, setExpired] = useState(() => Date.now() >= expiresAt)
  const address = target.href
  const mountIsolatedFrame = useCallback((frame: HTMLIFrameElement | null) => {
    if (!frame) return
    frame.setAttribute('credentialless', '')
    if (frame.getAttribute('src') !== address) frame.src = address
  }, [address])

  useEffect(() => {
    let timer: number | undefined

    function scheduleExpiry() {
      window.clearTimeout(timer)
      timer = window.setTimeout(updateExpiry, Math.max(0, expiresAt - Date.now()))
    }

    function updateExpiry() {
      if (Date.now() >= expiresAt) {
        window.clearTimeout(timer)
        setExpired(true)
      } else {
        scheduleExpiry()
      }
    }

    scheduleExpiry()
    window.addEventListener('pageshow', updateExpiry)
    document.addEventListener('visibilitychange', updateExpiry)
    return () => {
      window.clearTimeout(timer)
      window.removeEventListener('pageshow', updateExpiry)
      document.removeEventListener('visibilitychange', updateExpiry)
    }
  }, [expiresAt])

  useEffect(() => {
    if (expired) endSecretSession()
  }, [expired])

  const mode = expired ? null : frameMode(target)
  const originalLink = (
    <a className="button button-primary reader-link" href={target.href} referrerPolicy="no-referrer">
      일반 브라우저로 이어서 열기 <span aria-hidden="true">↗</span>
    </a>
  )

  return (
    <div className="reader">
      <header className="reader-bar">
        <div className="reader-meta">
          <strong>Secret Page</strong>
          <span title={target.host}>{target.host}</span>
        </div>
        {!expired && (
          <time dateTime={new Date(expiresAt).toISOString()}>
            {expiryFormat.format(expiresAt)}까지
          </time>
        )}
        {originalLink}
      </header>
      {mode ? (
        <main className="reader-content">
          {mode === 'isolated' && (
            <p className="reader-frame-note">
              분리된 저장소에서 열어요. 사이트에서 화면 삽입을 막으면 위 버튼으로 원본을 열 수 있어요.
            </p>
          )}
          <iframe
            ref={mode === 'isolated' ? mountIsolatedFrame : undefined}
            sandbox={mode === 'isolated' ? 'allow-scripts allow-same-origin' : ''}
            referrerPolicy="no-referrer"
            src={mode === 'demo' ? address : undefined}
            title={`${target.host} Secret Page 본문`}
          />
        </main>
      ) : (
        <main className="reader-fallback">
          <h1>{expired ? '열람 시간이 끝났어요' : '이 환경에서는 분리 열람을 사용할 수 없어요'}</h1>
          <p>{expired ? '이 Secret Page의 24시간 열람이 종료됐어요.' : '상단 버튼을 누르면 원본 사이트가 일반 탭에서 열려요.'}</p>
        </main>
      )}
    </div>
  )
}
