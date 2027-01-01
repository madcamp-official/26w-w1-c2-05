import { useState } from 'react'
import type { FormEvent } from 'react'
import QRCode from 'qrcode'
import { demoUrl, makeSecretLink, parseTarget } from './secretLink.ts'
import './App.css'

type GeneratedCode = { address: string; image: string; domain: string }

function App() {
  const [address, setAddress] = useState('')
  const [generated, setGenerated] = useState<GeneratedCode | null>(null)
  const [error, setError] = useState('')
  const [pending, setPending] = useState(false)
  const [copyMessage, setCopyMessage] = useState('')

  async function generate(value: string) {
    const target = parseTarget(value)
    setGenerated(null)
    setCopyMessage('')
    setError('')
    if (!target) {
      setError('https://로 시작하는 웹사이트 주소를 입력해 주세요.')
      return
    }

    setPending(true)
    try {
      const link = makeSecretLink(target)
      const image = await QRCode.toDataURL(link, {
        width: 1024,
        margin: 4,
        errorCorrectionLevel: 'M',
        color: { dark: '#101b18', light: '#ffffff' },
      })
      setGenerated({ address: link, image, domain: target.host })
    } catch {
      setError('이 주소로 QR을 만들 수 없어요. 더 짧은 주소를 입력해 주세요.')
    } finally {
      setPending(false)
    }
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!pending) void generate(address)
  }

  function useDemo() {
    const link = demoUrl().href
    setAddress(link)
    void generate(link)
  }

  async function copyLink() {
    if (!generated) return
    try {
      await navigator.clipboard.writeText(generated.address)
      setCopyMessage('스캔 링크를 복사했어요.')
    } catch {
      setCopyMessage('아래 주소를 선택해서 복사해 주세요.')
    }
  }

  const local = ['localhost', '127.0.0.1', '[::1]'].includes(window.location.hostname)

  return (
    <div className="maker-shell">
      <header className="site-header">
        <a href="./" className="wordmark" aria-label="Secret QR 제작 홈">
          <span className="brand-mark" aria-hidden="true"><i /><i /><i /><i /></span>
          Secret QR
        </a>
      </header>

      <main className="studio">
        <section className="maker">
          <h1>웹사이트를<br /><span>Secret QR</span>로.</h1>
          <p className="maker-intro">스캔하면 앱 설치 없이 Secret Page가 열려요. 지원 환경에서는 원본 사이트를 기존 쿠키와 분리해 보여줘요.</p>

          <form className="maker-form" onSubmit={handleSubmit}>
            <label htmlFor="target-address">웹사이트 주소</label>
            <input
              id="target-address"
              type="text"
              inputMode="url"
              autoComplete="url"
              spellCheck={false}
              placeholder="https://example.com"
              value={address}
              disabled={pending}
              aria-invalid={Boolean(error)}
              aria-describedby={error ? 'target-error' : undefined}
              onChange={(event) => {
                setAddress(event.target.value)
                setGenerated(null)
                setCopyMessage('')
                setError('')
              }}
            />
            {error && <p role="alert" id="target-error" className="form-error">{error}</p>}
            <div className="form-actions">
              <button type="submit" className="button button-primary" disabled={pending}>
                {pending ? 'QR 만드는 중…' : 'Secret QR 만들기'} <span aria-hidden="true">↗</span>
              </button>
              <button type="button" className="sample-button" onClick={useDemo} disabled={pending}>
                예시로 체험하기
              </button>
            </div>
          </form>
          {local && (
            <p className="local-note">
              현재 QR은 이 컴퓨터에서 열 수 있어요. 휴대폰으로 스캔하려면 네트워크 주소에서 다시 만들어 주세요.
            </p>
          )}
        </section>

        <section className="preview" aria-labelledby="preview-title">
          <header className="preview-header">
            <h2 id="preview-title">QR 미리보기</h2>
            <span>{generated ? generated.domain : 'PNG'}</span>
          </header>
          <div className="qr-stage">
            {generated ? (
              <img className="qr-image" src={generated.image} width="240" height="240" alt="Secret Page에 접속하는 QR 코드" />
            ) : (
              <div className="qr-placeholder" aria-hidden="true">
                <i /><i /><i /><i />
              </div>
            )}
          </div>
          {generated ? (
            <div className="preview-actions">
              <div className="result-buttons">
                <a className="button button-download" href={generated.image} download="secret-qr.png">PNG 다운로드</a>
                <a className="button button-preview" href={generated.address} target="_blank" rel="noreferrer">
                  Secret Page 열기 <span aria-hidden="true">↗</span>
                </a>
              </div>
              <div className="share">
                <input aria-label="스캔 링크" value={generated.address} readOnly onFocus={(event) => event.currentTarget.select()} />
                <button type="button" onClick={() => void copyLink()}>링크 복사</button>
              </div>
              <p className="copy-status" role="status">{copyMessage}</p>
            </div>
          ) : (
            <p className="preview-empty" role="status">{pending ? 'QR을 만들고 있어요.' : '만든 QR이 여기에 표시돼요.'}</p>
          )}
        </section>
      </main>
    </div>
  )
}

export default App
