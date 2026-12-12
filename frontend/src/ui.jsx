import React, { useEffect, useState, useCallback } from 'react'
import { api } from './api.js'

export const TIER_CLASS = {
  'Staff review required': 'review', Critical: 'critical', High: 'high', Elevated: 'elevated', Routine: 'routine', Unknown: 'unknown',
}
export const TRANSPORT = {
  EXISTING_DELIVERY: { label: 'Existing MCFB delivery', color: '#2f7d4f', cls: 't-existing' },
  SELF_PICKUP: { label: 'Partner self-pickup', color: '#6b4fa3', cls: 't-pickup' },
  CONSOLIDATED: { label: 'Potential consolidated delivery', color: '#c98a12', cls: 't-consolidated' },
  DEDICATED: { label: 'Dedicated new delivery', color: '#7A0019', cls: 't-dedicated' },
  UNKNOWN: { label: 'Transportation unknown', color: '#7a7a74', cls: 't-unknown' },
}
export const TRANSPORT_BY_LABEL = Object.fromEntries(Object.values(TRANSPORT).map(t => [t.label, t]))

export function Tier({ t }) {
  return <span className={'badge tier-' + (TIER_CLASS[t] || 'unknown')}>{t}</span>
}
export function Transport({ c }) {
  const t = TRANSPORT[c]
  if (!t) return <span className="badge t-unknown">n/a</span>
  return <span className={'badge ' + t.cls}>{t.label}</span>
}
export function Status({ s }) {
  const cls = s === 'PROPOSED' || s === 'ELIGIBLE' ? 'ok' : s === 'CONDITIONAL' ? 'cond' : s === 'EXCLUDED' ? 'excl' : 'neutral'
  const label = s === 'PROPOSED' ? 'Proposed (data complete)' : s === 'CONDITIONAL' ? 'Conditional: verify' : s
  return <span className={'badge st-' + cls}>{label}</span>
}
export function Evidence({ e }) {
  const m = { LABEL: ['Label date (recorded)', 'ev-label'], CATEGORY_ESTIMATE: ['Category estimate', 'ev-est'], NONE: ['No date', 'ev-none'] }
  const [l, c] = m[e] || ['?', 'ev-none']
  return <span className={'badge ' + c}>{l}</span>
}

export function Kpi({ label, value, sub, tone }) {
  return (
    <div className={'kpi ' + (tone || '')}>
      <div className="kpi-value">{value}</div>
      <div className="kpi-label">{label}</div>
      {sub && <div className="kpi-sub">{sub}</div>}
    </div>
  )
}

export const fmt = (n) => (n === null || n === undefined || Number.isNaN(n) ? '–' : Math.round(n).toLocaleString())

export function useApi(path, deps = []) {
  const [data, setData] = useState(null)
  const [error, setError] = useState(null)
  const [loading, setLoading] = useState(true)
  const load = useCallback(() => {
    if (!path) return
    setLoading(true)
    api.get(path).then(d => { setData(d); setError(null) }).catch(e => setError(e.message)).finally(() => setLoading(false))
  }, [path])
  useEffect(() => { load() }, [load, ...deps])
  return { data, error, loading, reload: load }
}

export function Loading({ what }) { return <div className="muted pad">Loading {what || ''}…</div> }
export function ErrorBox({ error }) { return error ? <div className="alert error">{error}</div> : null }

export function Section({ title, children, right, note }) {
  return (
    <section className="card">
      <div className="card-head"><h3>{title}</h3>{right}</div>
      {note && <div className="note">{note}</div>}
      {children}
    </section>
  )
}

export function Select({ value, onChange, options, all = 'All' }) {
  return (
    <select value={value} onChange={e => onChange(e.target.value)}>
      {all !== null && <option value="">{all}</option>}
      {options.map(o => typeof o === 'string' ? <option key={o} value={o}>{o}</option> : <option key={o.value} value={o.value}>{o.label}</option>)}
    </select>
  )
}
