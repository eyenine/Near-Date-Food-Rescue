import React, { useMemo, useState } from 'react'
import { TRANSPORT } from '../ui.jsx'

// Schematic network map. Positions are SYNTHETIC approximate ZIP centroids; lines are straight, never roads.
export default function NetworkMap({ geo, trips, trucks, partners }) {
  const [hover, setHover] = useState(null)
  const zipOf = useMemo(() => Object.fromEntries(partners.map(p => [p.id, p.zip])), [partners])
  const W = 760, H = 460, PAD = 40
  const proj = useMemo(() => {
    const pts = [...Object.values(geo.zips), geo.warehouse].filter(Boolean)
    const lat0 = pts.reduce((s, p) => s + p[0], 0) / pts.length
    const k = Math.cos(lat0 * Math.PI / 180)
    const xs = pts.map(p => p[1] * k), ys = pts.map(p => p[0])
    const minX = Math.min(...xs), maxX = Math.max(...xs), minY = Math.min(...ys), maxY = Math.max(...ys)
    const s = Math.min((W - 2 * PAD) / (maxX - minX || 1), (H - 2 * PAD) / (maxY - minY || 1))
    const ox = (W - s * (maxX - minX)) / 2, oy = (H - s * (maxY - minY)) / 2
    return ([lat, lon]) => [ox + (lon * k - minX) * s, H - (oy + (lat - minY) * s)]
  }, [geo])
  const wh = geo.warehouse && proj(geo.warehouse)
  const at = zip => geo.zips[zip] && proj(geo.zips[zip])
  const caseByZip = {}
  trips.forEach(t => { caseByZip[t.zip] = (caseByZip[t.zip] || 0) + t.cases })
  const unplaced = trips.filter(t => !at(t.zip))

  return (
    <div>
      <svg className="netmap" viewBox={`0 0 ${W} ${H}`} role="img" aria-label="Schematic network map with synthetic approximate ZIP locations">
        {trucks.map(t => {
          const pts = [wh, ...t.stopPartnerIds.map(id => at(zipOf[id])).filter(Boolean), wh].filter(Boolean)
          return <polyline key={t.id} points={pts.map(p => p.join(',')).join(' ')} fill="none" stroke="#2f7d4f" strokeOpacity="0.18" strokeWidth="6" strokeLinejoin="round">
            <title>{t.id} (SYNTHETIC route) {t.date} {t.departureTime}: stops {t.stopPartnerIds.join(', ')}, spare {t.spareCapacityPallets} pallets</title></polyline>
        })}
        {wh && trips.map((t, i) => {
          const p = at(t.zip); if (!p) return null
          const c = TRANSPORT[t.cls]?.color || '#999'
          const dash = t.cls === 'SELF_PICKUP' ? '6 4' : t.cls === 'UNKNOWN' ? '2 4' : t.cls === 'CONSOLIDATED' ? '10 3' : null
          const on = hover === i
          return <line key={i} x1={wh[0]} y1={wh[1]} x2={p[0]} y2={p[1]} stroke={c} strokeWidth={on ? 5 : Math.min(5, 1.5 + t.cases / 25)} strokeDasharray={dash} strokeOpacity={hover === null || on ? 0.85 : 0.2}
            onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)}>
            <title>{TRANSPORT[t.cls]?.label}: {t.partnerId} ({t.zip} {t.town}) · {t.cases} cases · {t.pallets.join(', ')}</title></line>
        })}
        {Object.entries(geo.zips).map(([z, ll]) => {
          const [x, y] = proj(ll); const n = caseByZip[z] || 0
          return <g key={z}><circle cx={x} cy={y} r={n ? 6 : 3.5} fill={n ? '#2b2d2f' : '#bbb'} /><text x={x + 7} y={y + 3}>{z}{n ? ` · ${n} cs` : ''}</text></g>
        })}
        {wh && <g><rect x={wh[0] - 8} y={wh[1] - 8} width="16" height="16" fill="#C8102E" /><text x={wh[0] + 11} y={wh[1] - 6} style={{ fontWeight: 700 }}>MCFB (assumed location, SYNTHETIC)</text></g>}
        <text x={10} y={H - 10} style={{ fontSize: 11, fill: '#555' }}>Schematic only. SYNTHETIC approximate ZIP centroids; straight lines, not roads or routes.</text>
      </svg>
      <div className="legend">
        {Object.entries(TRANSPORT).map(([k, t]) => <span key={k}><i style={{ background: t.color }} />{t.label}</span>)}
        <span><i style={{ background: '#2f7d4f', opacity: 0.25, height: 6 }} />SYNTHETIC truck route (loop)</span>
      </div>
      {unplaced.length > 0 && <div className="muted small">Not placed (no approximate location for ZIP): {unplaced.map(t => t.partnerId + ' ' + t.zip).join(', ')}</div>}
    </div>
  )
}
