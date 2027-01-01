const sessionDurationMs = 24 * 60 * 60 * 1000
const demoFile = 'demo.html'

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

function allowedOrigins() {
  const configured = import.meta.env.VITE_SECRET_EMBED_ORIGINS ?? ''
  return new Set<string>(configured.split(',').map((origin: string) => origin.trim()))
}

export function frameMode(target: URL): 'demo' | 'isolated' | null {
  if (isDemo(target)) return 'demo'
  if (target.origin === window.location.origin || !allowedOrigins().has(target.origin)) return null
  return 'credentialless' in HTMLIFrameElement.prototype ? 'isolated' : null
}
