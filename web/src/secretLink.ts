const sessionDurationMs = 24 * 60 * 60 * 1000
const demoFile = 'demo.html'
const endedParam = 'ended'

export type Route =
  | { kind: 'maker' }
  | { kind: 'invalid' }
  | { kind: 'reader'; target: URL; expiresAt: number }

export function demoUrl() {
  return new URL(demoFile, window.location.href)
}

function isDemo(target: URL) {
  return target.href === demoUrl().href
}

export function parseTarget(value: string) {
  let target: URL
  try {
    target = new URL(value.trim())
  } catch {
    return null
  }
  if (target.username || target.password) return null
  return target.protocol === 'https:' || isDemo(target) ? target : null
}

export function makeSecretLink(target: URL) {
  const link = new URL(window.location.href)
  link.search = ''
  link.hash = new URLSearchParams({ secret: target.href }).toString()
  return link.href
}

export function makerUrl() {
  const url = new URL(window.location.href)
  url.search = ''
  url.hash = ''
  return url.href
}

export function readRoute(): Route {
  const locationKey = window.location.hash
  const params = new URLSearchParams(locationKey.slice(1))
  if (!params.has('secret')) return { kind: 'maker' }

  const target = parseTarget(params.get('secret') ?? '')
  if (!target) return { kind: 'invalid' }

  if (new URLSearchParams(window.location.search).has(endedParam)) {
    return { kind: 'reader', target, expiresAt: 0 }
  }

  const previous = window.history.state?.secretSession
  if (previous?.locationKey === locationKey && Number.isFinite(previous.expiresAt)) {
    return { kind: 'reader', target, expiresAt: previous.expiresAt }
  }

  const expiresAt = Date.now() + sessionDurationMs
  window.history.replaceState(
    { ...window.history.state, secretSession: { locationKey, expiresAt } },
    '',
  )
  return { kind: 'reader', target, expiresAt }
}

export function endSecretSession() {
  const end = new URL(window.location.href)
  if (end.searchParams.has(endedParam)) return
  window.close()
  if (!window.closed) {
    // A new document discards the credentialless storage of the expired page.
    end.searchParams.set(endedParam, '1')
    window.location.replace(end.href)
  }
}

export function frameMode(target: URL): 'demo' | 'isolated' | null {
  if (isDemo(target)) return 'demo'
  if (target.origin === window.location.origin || !window.isSecureContext) return null
  return target.protocol === 'https:' && 'credentialless' in HTMLIFrameElement.prototype
    ? 'isolated'
    : null
}
