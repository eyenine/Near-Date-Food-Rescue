import React, { useState } from 'react'
import { useApi, ErrorBox } from './ui.jsx'
import Overview from './pages/Overview.jsx'
import UrgentInventory from './pages/UrgentInventory.jsx'
import PartnerMatching from './pages/PartnerMatching.jsx'
import TransportPlanner from './pages/TransportPlanner.jsx'
import AllocationPlanner from './pages/AllocationPlanner.jsx'
import ImpactComparison from './pages/ImpactComparison.jsx'
import OfferCenter from './pages/OfferCenter.jsx'
import WarehouseReport from './pages/WarehouseReport.jsx'
import DataQuality from './pages/DataQuality.jsx'

const PAGES = [
  ['overview', 'Overview', Overview],
  ['inventory', 'Urgent Inventory', UrgentInventory],
  ['matching', 'Smart Partner Matching', PartnerMatching],
  ['transport', 'Transportation Planner', TransportPlanner],
  ['allocation', 'Joint Allocation Optimizer', AllocationPlanner],
  ['impact', 'Impact Comparison', ImpactComparison],
  ['offers', 'Offer & Approval Center', OfferCenter],
  ['report', 'Warehouse Report', WarehouseReport],
  ['quality', 'Data Quality & Assistant', DataQuality],
]

export const DEFAULT_WEIGHTS = { timing: 35, transport: 30, capacity: 20, proximity: 15 }

function friendlyDate(iso) {
  if (!iso) return ''
  const [y, mo, d] = iso.split('-').map(Number)
  return new Date(y, mo - 1, d).toLocaleDateString('en-US', { weekday: 'short', month: 'short', day: 'numeric', year: 'numeric' })
}

export default function App() {
  const meta = useApi('/meta')
  const [page, setPage] = useState('overview')
  const [focusPallet, setFocusPallet] = useState(null)
  const [settings, setSettings] = useState({ date: '2026-12-11', window: 2, maxPallets: 0, maxPartners: 2, weights: DEFAULT_WEIGHTS, demo: true })
  const set = (k, v) => setSettings(s => ({ ...s, [k]: v }))
  const go = (p, pallet) => { if (pallet) setFocusPallet(pallet); setPage(p); window.scrollTo(0, 0) }
  const Page = PAGES.find(p => p[0] === page)[2]
  const m = meta.data
  const stale = m ? Math.round((new Date(settings.date) - new Date(m.snapshotDate)) / 86400000) : 0

  return (
    <div className="app">
      <aside className="sidebar">
        <div className="brand">
          <div className="logo">N</div>
          <div>
            <div className="brand-name">Nourish AI</div>
            <div className="brand-tag">Right Food. Right Partner. Right Route. Right Time.</div>
          </div>
        </div>
        <nav>
          {PAGES.map(([id, label], i) => (
            <button key={id} className={'nav ' + (page === id ? 'active' : '')} onClick={() => go(id)}>
              <span className="nav-num">{i + 1}</span>{label}
            </button>
          ))}
        </nav>
        <div className="side-settings">
          <label>Analysis date
            <input type="date" value={settings.date} min="2026-12-11" max="2026-12-31" onChange={e => set('date', e.target.value)} />
          </label>
          <label>Rescue window (days)
            <input type="number" min="0" max="7" value={settings.window} onChange={e => set('window', Number(e.target.value))} />
          </label>
          <div className="muted small">Window = how far ahead a partner distribution may be, capped by each pallet's days left.</div>
          <label className="toggle">
            <input type="checkbox" checked={!!settings.demo} onChange={e => set('demo', e.target.checked)} />
            Include SYNTHETIC demo data
          </label>
          <div className="muted small">Invented truck routes with capacity, partner food preferences and approximate ZIP locations. Not MCFB data. Turn off to see results from the real exports only.</div>
        </div>
        <div className="side-foot">Decision support only. Staff make every food-safety and destination decision. Nothing is written to Primarius and nothing is sent automatically.</div>
      </aside>
      <main>
        <header className="topbar">
          <div>
            <h1>{PAGES.find(p => p[0] === page)[1]}</h1>
          </div>
          {m && (
            <div className={'date-chip ' + (stale > 0 ? 'stale' : '')}
                 title={`Analysis date ${settings.date} · data as of ${m.snapshotDate} 6:30 AM (static Primarius export)`}>
              <span className="date-chip-icon" aria-hidden="true">📅</span>
              <span className="date-chip-text">{friendlyDate(settings.date)}</span>
              {stale > 0 && <span className="date-chip-warn">Export is {stale} day{stale === 1 ? '' : 's'} old: re-export before acting</span>}
            </div>
          )}
        </header>
        {settings.demo && <div className="alert synthetic"><b>SYNTHETIC demo data is ON.</b> Truck routes, vehicle capacities, partner food preferences and ZIP locations marked SYNTHETIC are invented for the demo (folder <code>synthetic-data/</code>). They are not MCFB records. Inventory, partners, calendar and orders still come from the real exports.</div>}
        <ErrorBox error={meta.error} />
        {m && <Page settings={settings} setSettings={setSettings} meta={m} go={go} focusPallet={focusPallet} setFocusPallet={setFocusPallet} />}
      </main>
    </div>
  )
}
