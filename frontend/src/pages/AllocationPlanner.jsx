import React, { useState } from 'react'
import { useApi, Section, Loading, ErrorBox, Transport, Status, fmt, Kpi } from '../ui.jsx'
import { qs } from '../api.js'
import { createOfferFrom } from './PartnerMatching.jsx'
import { DEFAULT_WEIGHTS } from '../App.jsx'

export function Controls({ settings, setSettings, showStrategy, strategy, setStrategy }) {
  const set = (k, v) => setSettings(s => ({ ...s, [k]: v }))
  const setW = (k, v) => setSettings(s => ({ ...s, weights: { ...s.weights, [k]: Number(v) } }))
  return (
    <div className="filters card">
      {showStrategy && <label>Strategy<select value={strategy} onChange={e => setStrategy(e.target.value)}>
        <option value="JOINT">Proposed B: joint partner + transport</option><option value="PARTNER_ONLY">Baseline A: partner-only</option>
        <option value="DONATION_DATE_FIRST">Oldest donation date first</option><option value="RECEIVED_DATE_FIRST">Oldest received date first</option></select></label>}
      <label>Daily processing capacity (pallets, 0 = unlimited)<input type="number" min="0" value={settings.maxPallets} onChange={e => set('maxPallets', Number(e.target.value))} style={{ width: 110 }} /></label>
      <label>Max partners per pallet<input type="number" min="1" max="5" value={settings.maxPartners} onChange={e => set('maxPartners', Number(e.target.value))} style={{ width: 90 }} /></label>
      <label>Rescue window (days)<input type="number" min="0" max="7" value={settings.window} onChange={e => set('window', Number(e.target.value))} style={{ width: 80 }} /></label>
      {Object.keys(DEFAULT_WEIGHTS).map(k => <label key={k}>{k} weight: {settings.weights[k]}<input type="range" min="0" max="60" value={settings.weights[k]} onChange={e => setW(k, e.target.value)} /></label>)}
      <button className="btn secondary" onClick={() => setSettings(s => ({ ...s, weights: DEFAULT_WEIGHTS, maxPallets: 0, maxPartners: 2, window: 2 }))}>Reset</button>
    </div>
  )
}

export default function AllocationPlanner({ settings, setSettings, go }) {
  const [strategy, setStrategy] = useState('JOINT')
  const plan = useApi('/plan' + qs(settings, { strategy }))
  const [msg, setMsg] = useState(null)
  const [open, setOpen] = useState(null)
  const d = plan.data

  const offer = async (l) => {
    try {
      const o = await createOfferFrom({ palletId: l.palletId, itemDescription: l.itemDescription, category: l.category, storage: l.storage, location: l.location },
        { ...l, partnerLabel: l.partnerLabel, nextDistributionDate: l.distributionDate }, l.cases)
      setMsg({ level: 'ok', text: `Offer ${o.id} created (${o.cases} cases of ${l.palletId} held for ${l.partnerId}). Verify and approve it in the Offer & Approval Center.` })
      plan.reload()
    } catch (e) { setMsg({ level: 'error', text: e.message }) }
  }

  const table = (lines, title, note) => (
    <Section title={`${title} (${lines.length})`} note={note}>
      <div className="table-wrap"><table>
        <thead><tr><th>Pallet</th><th>Item</th><th>Urgency</th><th>Partner</th><th>Cases</th><th>Est. lbs</th><th>Distribution</th><th>Transport</th><th>Trip by</th><th>Score</th><th>Status</th><th></th></tr></thead>
        <tbody>{lines.map((l, i) => {
          const k = l.palletId + l.partnerId
          return <React.Fragment key={k}>
            <tr className="clickable" onClick={() => setOpen(open === k ? null : k)}>
              <td><b>{l.palletId}</b><div className="small muted">{l.location}</div></td><td>{l.itemDescription}<div className="small muted">{l.storage}</div></td><td>{l.tier} ({l.daysLeft}d)</td>
              <td><b>{l.partnerId}</b><div className="small muted">{l.partnerTown} {l.partnerZip}</div></td><td>{l.cases}</td><td>{fmt(l.estLbs)}</td><td>{l.distributionDate}</td>
              <td><Transport c={l.transportClass} /></td><td>{l.tripDate || 'tbd'}{l.truckId ? ' · ' + l.truckId : ''}</td><td>{l.score}</td><td><Status s={l.status} /></td>
              <td><button className="btn secondary" onClick={(e) => { e.stopPropagation(); offer(l) }}>Create offer</button></td>
            </tr>
            {open === k && <tr><td colSpan={12} style={{ background: '#FCFAFA' }}>
              <div><b>Rationale:</b> {l.rationale}</div>
              <div className="small"><b>Transport evidence:</b> {l.transportEvidence} [{l.transportSource}]{/SYNTHETIC/i.test(l.transportSource || '') && <span className="syn-tag">SYNTHETIC</span>}</div>
              {l.conditions.length > 0 && <div className="small"><b>Conditions to clear:</b> {l.conditions.join('; ')}</div>}
              <div className="small"><b>Staff checks:</b> {l.staffChecks.join('; ')}</div>
            </td></tr>}
          </React.Fragment>
        })}</tbody>
      </table></div>
    </Section>)

  return (
    <div>
      <Controls settings={settings} setSettings={setSettings} showStrategy strategy={strategy} setStrategy={setStrategy} />
      {plan.loading && <Loading what="allocation" />}
      <ErrorBox error={plan.error} />
      {msg && <div className={'alert ' + msg.level}>{msg.text} {msg.level === 'ok' && <button className="btn secondary" onClick={() => go('offers')}>Open Offer Center</button>}</div>}
      {d && <>
        <div className="alert info">{d.strategyDescription}. Decision x(pallet, partner, transport): urgency-first greedy, re-evaluated after every assignment so partner capacity, truck capacity and planned trips stay consistent across pallets. A second split needs ≥5 cases. Existing orders are never touched. Nothing here is approved.</div>
        <div className="kpis">
          <Kpi label="Urgent pallets reached" value={`${d.metrics.urgentPalletsReached} / ${d.metrics.urgentPallets}`} />
          <Kpi label="Potentially allocated urgent lbs" value={fmt(d.metrics.urgentLbsAllocatedEst)} sub={`${d.metrics.urgentCoveragePct}% coverage (modelled)`} />
          <Kpi label="Unallocated urgent lbs" value={fmt(d.metrics.urgentLbsUnallocatedEst)} tone="red" />
          <Kpi label="Cases proposed" value={fmt(d.metrics.casesAllocated)} sub={`${d.metrics.allocationLines} lines · ${d.metrics.partnersUsed} partners`} />
          <Kpi label="Existing trips / pickups" value={`${d.metrics.existingTripsUsed} / ${d.metrics.selfPickupsUsed}`} />
          <Kpi label="Consolidated / dedicated" value={`${d.metrics.consolidatedStops} / ${d.metrics.dedicatedTripsRequired}`} tone="amber" />
          <Kpi label="Pallets processed" value={d.metrics.palletsProcessed} sub={`daily capacity ${d.parameters.maxPalletsPerDay}`} />
        </div>
        <div className="row" style={{ marginBottom: 12 }}><a className="btn" href={'/api/reports/plan.csv' + qs(settings, { strategy })}>Download plan CSV</a></div>
        {table(d.lines.filter(l => l.status === 'PROPOSED'), 'Proposed: recorded data complete', 'Every mandatory check passed with recorded data. Still needs staff approval before anything moves.')}
        {table(d.lines.filter(l => l.status === 'CONDITIONAL'), 'Conditional: verify before approval', 'Passed the mandatory checks but something is missing or needs a call (same-day willingness, transport, capacity).')}
        <Section title={`Unmatched urgent stock and escalation queue (${d.unmatched.length})`} note="Escalation pathways are suggestions only; their availability is not in the data.">
          {d.unmatched.length === 0 ? <div className="muted">All urgent uncommitted stock has a proposed destination.</div> :
            <table><thead><tr><th>Pallet</th><th>Item</th><th>Urgency</th><th>Cases left</th><th>Est. lbs</th><th>Reason</th><th>Escalation</th></tr></thead><tbody>
              {d.unmatched.map(u => <tr key={u.palletId}><td>{u.palletId}</td><td>{u.itemDescription} ({u.storage})</td><td>{u.tier} ({u.daysLeft}d)</td><td>{u.unallocatedCases}</td><td>{fmt(u.unallocatedLbs)}</td><td className="small">{u.reason}</td><td className="small"><ul className="tight">{u.escalation.map((e, i) => <li key={i}>{e}</li>)}</ul></td></tr>)}
            </tbody></table>}
        </Section>
      </>}
    </div>
  )
}
