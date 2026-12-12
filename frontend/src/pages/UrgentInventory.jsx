import React, { useMemo, useState } from 'react'
import { useApi, Section, Loading, ErrorBox, Tier, Evidence, Select, fmt } from '../ui.jsx'
import { qs } from '../api.js'
import { tierLabel } from './Overview.jsx'

export default function UrgentInventory({ settings, meta, go }) {
  const pallets = useApi('/pallets' + qs(settings))
  const [f, setF] = useState({ category: '', storage: '', tier: 'urgent', q: '', sorted: '' })
  const [open, setOpen] = useState(null)
  const setf = (k) => (v) => setF(s => ({ ...s, [k]: v }))
  const rows = useMemo(() => (pallets.data || []).filter(a => {
    const p = a.pallet
    const t = a.tier
    const tierOk = f.tier === '' ? true : f.tier === 'urgent' ? ['STAFF_REVIEW', 'CRITICAL', 'HIGH', 'ELEVATED', 'UNKNOWN'].includes(t) : t === f.tier
    return tierOk && (!f.category || p.category === f.category) && (!f.storage || p.storage === f.storage)
      && (!f.sorted || (f.sorted === 'yes' ? !!p.sortedOn : !p.sortedOn))
      && (!f.q || (p.palletId + ' ' + p.itemDescription + ' ' + p.location).toLowerCase().includes(f.q.toLowerCase()))
  }), [pallets.data, f])
  if (pallets.loading && !pallets.data) return <Loading what="pallets" />
  if (pallets.error) return <ErrorBox error={pallets.error} />

  return (
    <div>
      <div className="alert info">Morning priority list. Order: urgency tier, then fewest days left, then most uncommitted pounds. Days left come from the recorded label date when present, otherwise from the export's category estimate (illustrative, shifted by the analysis date). Sorting never resets shelf life. Thresholds: ≤0 staff review · 1 critical · 2 high · 3–5 elevated · &gt;5 routine.</div>
      <Section title={`Pallets (${rows.length})`} right={<a className="btn" href={'/api/reports/priority.csv' + qs(settings)}>Download CSV</a>}>
        <div className="filters">
          <label>Urgency<Select value={f.tier} onChange={setf('tier')} all="All tiers" options={[{ value: 'urgent', label: 'Needs attention (non-routine)' }, ...['STAFF_REVIEW', 'CRITICAL', 'HIGH', 'ELEVATED', 'ROUTINE', 'UNKNOWN'].map(t => ({ value: t, label: tierLabel(t) }))]} /></label>
          <label>Category<Select value={f.category} onChange={setf('category')} options={meta.filters.categories} /></label>
          <label>Storage<Select value={f.storage} onChange={setf('storage')} options={meta.filters.storage} /></label>
          <label>Sorted items<Select value={f.sorted} onChange={setf('sorted')} options={[{ value: 'yes', label: 'Sorted only' }, { value: 'no', label: 'Not sorted' }]} /></label>
          <label>Search<input value={f.q} onChange={e => setf('q')(e.target.value)} placeholder="PID, item, location" /></label>
        </div>
        <div className="table-wrap"><table>
          <thead><tr><th>#</th><th>Pallet</th><th>Item</th><th>Category</th><th>Storage</th><th>Location</th><th>Donated</th><th>Received</th><th>Label date</th><th>Days left</th><th>Evidence</th><th>Urgency</th><th>On hand</th><th>Open orders</th><th>Avail.</th><th>Est. lbs</th></tr></thead>
          <tbody>{rows.map(a => {
            const p = a.pallet
            const isOpen = open === p.palletId
            return (
              <React.Fragment key={p.palletId}>
                <tr className={'clickable ' + (isOpen ? 'sel' : '')} onClick={() => setOpen(isOpen ? null : p.palletId)}>
                  <td>{a.rank}</td><td><b>{p.palletId}</b>{p.sortedOn && <div className="small muted">sorted {p.sortedOn}</div>}</td><td>{p.itemDescription}</td><td>{p.category}</td><td>{p.storage}</td><td>{p.location}</td>
                  <td>{p.donationDateOnRecord}</td><td>{p.receivedDate}</td><td>{p.dateOnLabel || <span className="muted">blank</span>}</td><td><b>{a.daysLeft ?? '?'}</b></td>
                  <td><Evidence e={a.evidenceType} /></td><td><Tier t={tierLabel(a.tier)} /></td><td>{p.casesOnHand ?? p.rawCasesOnHand}</td><td>{p.casesOnOpenOrders ?? p.rawCasesOnOpenOrders}</td>
                  <td><b>{a.availableCases}</b>{a.locallyReservedCases > 0 && <div className="small muted">{a.locallyReservedCases} held by offers</div>}</td><td>{fmt(a.availableLbsEstimate)}</td>
                </tr>
                {isOpen && <tr><td colSpan={16} style={{ background: '#FCFAFA' }}>
                  <div className="grid g2">
                    <div>
                      <div><b>Why:</b> {a.explanation}</div>
                      <div className="small" style={{ marginTop: 6 }}><b>Date evidence:</b> {a.evidenceText} · confidence {a.confidence}</div>
                      <div className="small"><b>Source fields:</b> date_on_label, est_days_left, est_basis, cases_on_hand − cases_on_open_orders, lbs (pro-rated)</div>
                      <div style={{ marginTop: 6 }}><b>Recommended next action:</b> {a.nextAction}</div>
                    </div>
                    <div>
                      <b>Flags</b><ul className="tight">{a.flags.length ? a.flags.map((x, i) => <li key={i}>{x}</li>) : <li className="muted">none</li>}</ul>
                      <b>Staff verification</b><ul className="tight">{a.verification.map((x, i) => <li key={i}>{x}</li>)}</ul>
                      {['CRITICAL', 'HIGH', 'ELEVATED'].includes(a.tier) && a.availableCases > 0 && <button className="btn" onClick={() => go('matching', p.palletId)}>Find partners for {p.palletId}</button>}
                    </div>
                  </div>
                </td></tr>}
              </React.Fragment>)
          })}</tbody>
        </table></div>
      </Section>
    </div>
  )
}
