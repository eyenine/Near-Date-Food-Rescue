// Thin client for the Spring Boot API. All calls go through the Vite proxy (/api -> :8080).

export function qs(settings, extra = {}) {
  const p = new URLSearchParams()
  const s = settings || {}
  const add = (k, v) => { if (v !== undefined && v !== null && v !== '') p.set(k, v) }
  add('date', s.date)
  add('window', s.window)
  add('maxPallets', s.maxPallets)
  add('maxPartners', s.maxPartners)
  if (s.demo) add('demo', 'true')
  if (s.weights) {
    add('wTiming', s.weights.timing); add('wTransport', s.weights.transport)
    add('wCapacity', s.weights.capacity); add('wProximity', s.weights.proximity)
  }
  Object.entries(extra).forEach(([k, v]) => add(k, v))
  const str = p.toString()
  return str ? '?' + str : ''
}

async function handle(res) {
  const text = await res.text()
  let body = null
  try { body = text ? JSON.parse(text) : null } catch { body = text }
  if (!res.ok) {
    const specific = body && typeof body === 'object' && body.error && body.error !== 'Bad Request' && body.error !== 'Internal Server Error' ? body.error : null
    if (specific) throw new Error(specific)
    if (res.status >= 500 && !(body && body.status)) throw new Error(`Cannot reach the Nourish backend (HTTP ${res.status}). Make sure the backend window is running on port 8080, then refresh.`)
    if (res.status === 400) throw new Error('The request had an invalid setting (check the analysis date and rescue window in the sidebar).')
    throw new Error(`Request failed (HTTP ${res.status}${body && body.error ? ': ' + body.error : ''})`)
  }
  return body
}

export const api = {
  get: (path) => fetch('/api' + path).then(handle),
  post: (path, data) => fetch('/api' + path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data || {}) }).then(handle),
  put: (path, data) => fetch('/api' + path, { method: 'PUT', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data || {}) }).then(handle),
  del: (path) => fetch('/api' + path, { method: 'DELETE' }).then(handle),
}
