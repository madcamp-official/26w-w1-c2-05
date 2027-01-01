import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'
import SecretPage, { InvalidSecretPage } from './SecretPage.tsx'
import { readRoute } from './secretLink.ts'

const root = createRoot(document.getElementById('root')!)

function render() {
  const route = readRoute()
  document.title = route.kind === 'maker' ? 'Secret QR' : 'Secret Page'
  root.render(
    <StrictMode>
      {route.kind === 'maker' && <App />}
      {route.kind === 'invalid' && <InvalidSecretPage />}
      {route.kind === 'reader' && <SecretPage key={location.hash} {...route} />}
    </StrictMode>,
  )
}

window.addEventListener('hashchange', render)
render()
