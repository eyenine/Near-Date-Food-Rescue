import React, { useMemo, useState } from 'react'
import { BarChart, Bar, XAxis, YAxis, Tooltip, ResponsiveContainer, CartesianGrid, Cell, Legend } from 'recharts'
import { useApi, Kpi, Section, Loading, ErrorBox, Tier, Select, fmt, TRANSPORT, TRANSPORT_BY_LABEL, Evidence } from '../ui.jsx'
import { qs } from '../api.js'

const TIERS = ['Staff review required', 'Critical', 'High', 'Elevated', 'Routine', 'Unknown']
const TIER_COLORS = { 'Staff review required': '#1F1F1F', Critical: '#7A0019', High: '#D9480F', Elevated: '#B7791F', Routine: '#9A9A94', Unknown: '#CFCFCF' }
const URGENT = ['Critical', 'High', 'Elevated']

export default function Overview({ settings, meta, go }) {
  const pallets = useApi('/pallets' + qs(settings))
  const plan = useApi('/plan' + qs(settings))
  const activity = useApi('/calendar/activity' + qs(settings, { days: 7 }))
  const [f, setF] = useState({ category: '', storage: '', tier: '', zone: '', source: '', transport: '', partner: '' })
  const setf = (k) => (v) => setF(s => ({ ...s, [k]: v }))

  const fp = useMemo(() => (pallets.data || []).filter(a => {
    const p = a.pallet
    const zone = p.location.startsWith('DOCK') ? 'DOCK' : p.location[0]
    return (!f.category || p.category === f.category) && (!f.storage || p.storage === f.storage) && (!f.tier || a.tier === tierKey(f.tier))
      && (!f.zone || zone === f.zone) && (!f.source || p.source === f.source)
  }), [pallets.data, f])
  const ids = useMemo(() => new Set(fp.map(a => a.pallet.palletId)), [fp])
  const lines = useMemo(() => (plan.data?.lines || []).filter(l => ids.has(l.palletId)
    && (!f.transport || l.transportClass === f.transport) && (!f.partner || l.partnerId === f.partner)), [plan.data, ids, f])
  const unmatched = useMemo(() => (plan.data?.unmatched || []).filter(u => ids.has(u.palletId)), [plan.data, ids])

  if ((pallets.loading && !pallets.data) || (plan.loading && !plan.data)) return <Loading what="dashboard" />
  if (pallets.error || plan.error) return <ErrorBox error={pallets.error || plan.error} />

  const label = (a) => tierLabel(a.tier)
  const urgent = fp.filter(a => URGENT.includes(label(a)))
  const urgentLbs = urgent.reduce((s, a) => s + (a.availableLbsEstimate || 0), 0)
  const allocLbs = lines.reduce((s, l) => s + (l.estLbs || 0), 0)
  const urgentAlloc = lines.filter(l => URGENT.includes(l.tier)).reduce((s, l) => s + (l.estLbs || 0), 0)
  const trips = (cls) => new Set(lines.filter(l => l.transportClass === cls).map(l => l.partnerId + '|' + l.tripDate)).size
  const review = fp.filter(a => a.tier === 'STAFF_REVIEW')
  const noDate = fp.filter(a => a.evidenceType === 'NONE')
  const estimate = fp.filter(a => a.evidenceType === 'CATEGORY_ESTIMATE')

  const byTier = TIERS.map(t => ({ tier: t, pallets: fp.filter(a => label(a) === t).length, lbs: Math.round(fp.filter(a => label(a) === t).reduce((s, a) => s + (a.availableLbsEstimate || 0), 0)) }))
  const cats = {}
  urgent.forEach(a => { cats[a.pallet.category] = (cats[a.pallet.category] || 0) + (a.availableLbsEstimate || 0) })
  const byCat = Object.entries(cats).map(([k, v]) => ({ category: k, lbs: Math.round(v) })).sort((a, b) => b.lbs - a.lbs)
  const bins = [['≤0', d => d <= 0], ['1', d => d === 1], ['2', d => d === 2], ['3–5', d => d >= 3 && d <= 5], ['6–14', d => d >= 6 && d <= 14], ['15–60', d => d >= 15 && d <= 60], ['>60', d => d > 60]]
  const shelf = bins.map(([b, fn]) => ({ bin: b, lbs: Math.round(fp.filter(a => a.daysLeft !== null && fn(a.daysLeft)).reduce((s, a) => s + (a.availableLbsEstimate || 0), 0)) }))
  shelf.push({ bin: 'No date', lbs: Math.round(noDate.reduce((s, a) => s + (a.availableLbsEstimate || 0), 0)) })
  const byPartner = Object.values(lines.reduce((m, l) => { (m[l.partnerId] = m[l.partnerId] || { partner: l.partnerId, lbs: 0 }).lbs += l.estLbs || 0; return m }, {}))
    .map(x => ({ ...x, lbs: Math.round(x.lbs) })).sort((a, b) => b.lbs - a.lbs).slice(0, 12)
  const byTransport = Object.entries(TRANSPORT).map(([k, t]) => ({ method: t.label, key: k, lbs: Math.round(lines.filter(l => l.transportClass === k).reduce((s, l) => s + (l.estLbs || 0), 0)) }))
  const causes = Object.entries(unmatched.reduce((m, u) => { m[u.cause] = (m[u.cause] || 0) + (u.unallocatedLbs || 0); return m }, {})).map(([c, v]) => ({ cause: c, lbs: Math.round(v) }))
  const alerts = buildAlerts({ fp, review, noDate, unmatched, lines, meta, settings })

  return (
    <div>
      <div className="filters card">
        <label>Food category<Select value={f.category} onChange={setf('category')} options={meta.filters.categories} /></label>
        <label>Storage<Select value={f.storage} onChange={setf('storage')} options={meta.filters.storage} /></label>
        <label>Urgency<Select value={f.tier} onChange={setf('tier')} options={TIERS} /></label>
        <label>Warehouse zone<Select value={f.zone} onChange={setf('zone')} options={meta.filters.zones.map(z => ({ value: z, label: { C: 'C – cooler', D: 'D – dry', F: 'F – freezer', DOCK: 'Dock' }[z] || z }))} /></label>
        <label>Food source<Select value={f.source} onChange={setf('source')} options={meta.filters.sources} /></label>
        <label>Transport method<Select value={f.transport} onChange={setf('transport')} options={Object.entries(TRANSPORT).map(([k, t]) => ({ value: k, label: t.label }))} /></label>
        <label>Partner<Select value={f.partner} onChange={setf('partner')} options={[...new Set((plan.data?.lines || []).map(l => l.partnerId))].sort()} /></label>
        <span className="muted small">All KPIs and charts below follow these filters. Pounds for partial pallets are estimates (lbs × available ÷ cases on hand).</span>
      </div>

      <div className="kpis">
        <Kpi label="Pallets (filtered)" value={fp.length} sub={`of ${pallets.data.length} in export`} />
        <Kpi label="Urgent pallets (≤5 days)" value={urgent.length} tone="red" sub={`${urgent.filter(a => a.tier === 'CRITICAL' || a.tier === 'HIGH').length} critical/high`} />
        <Kpi label="Available uncommitted cases" value={fmt(fp.reduce((s, a) => s + a.availableCases, 0))} sub="on hand − open orders − local offers" />
        <Kpi label="Est. urgent uncommitted lbs" value={fmt(urgentLbs)} tone="red" sub="estimate" />
        <Kpi label="Needs staff review" value={review.length} tone="amber" sub="≤0 days left: no automatic matching" />
        <Kpi label="Missing / estimated dates" value={`${noDate.length} / ${estimate.length}`} tone="amber" sub="no date / category estimate" />
        <Kpi label="Partners in plan" value={new Set(lines.map(l => l.partnerId)).size} sub={`of ${meta.rowCounts['shared_partners.csv']} partners`} />
        <Kpi label="Potentially allocated lbs" value={fmt(allocLbs)} sub={`${urgentLbs ? Math.round(urgentAlloc / urgentLbs * 100) : 0}% of urgent lbs (modelled)`} />
        <Kpi label="Unallocated urgent lbs" value={fmt(Math.max(0, urgentLbs - urgentAlloc))} tone="red" sub={`${unmatched.length} pallet(s) with leftover stock`} />
        <Kpi label="Existing trips used" value={trips('EXISTING_DELIVERY')} sub="scheduled or staff-confirmed deliveries" />
        <Kpi label="Partner self-pickups" value={trips('SELF_PICKUP')} tone="purple" />
        <Kpi label="Consolidated stops" value={trips('CONSOLIDATED')} tone="amber" sub="added stops, to confirm" />
        <Kpi label="Dedicated trips needed" value={trips('DEDICATED')} tone="red" />
        <Kpi label="Conditional recommendations" value={lines.filter(l => l.status === 'CONDITIONAL').length} tone="amber" sub={`${lines.filter(l => l.status === 'PROPOSED').length} with complete data`} />
      </div>

      <Section title="Operational alerts">
        {alerts.map((a, i) => <div key={i} className={'alert ' + a.level}>{a.text}</div>)}
      </Section>

      <div className="grid g2">
        <Section title="Urgency distribution" note="Operational urgency tiers (not food-safety determinations).">
          <ResponsiveContainer width="100%" height={240}>
            <BarChart data={byTier}><CartesianGrid strokeDasharray="3 3" vertical={false} /><XAxis dataKey="tier" tick={{ fontSize: 12 }} interval={0} /><YAxis /><Tooltip />
              <Bar dataKey="pallets" name="Pallets">{byTier.map(d => <Cell key={d.tier} fill={TIER_COLORS[d.tier]} />)}</Bar></BarChart>
          </ResponsiveContainer>
        </Section>
        <Section title="Urgent inventory by category (est. lbs)">
          <ResponsiveContainer width="100%" height={240}>
            <BarChart data={byCat} layout="vertical" margin={{ left: 40 }}><CartesianGrid strokeDasharray="3 3" horizontal={false} /><XAxis type="number" /><YAxis type="category" dataKey="category" width={110} tick={{ fontSize: 12 }} /><Tooltip />
              <Bar dataKey="lbs" fill="#C8102E" name="Est. lbs" /></BarChart>
          </ResponsiveContainer>
        </Section>
        <Section title="Remaining shelf life (est. uncommitted lbs)" note="Days left from label dates where recorded, otherwise illustrative category estimates.">
          <ResponsiveContainer width="100%" height={240}>
            <BarChart data={shelf}><CartesianGrid strokeDasharray="3 3" vertical={false} /><XAxis dataKey="bin" /><YAxis /><Tooltip />
              <Bar dataKey="lbs" name="Est. lbs">{shelf.map((d, i) => <Cell key={i} fill={['#1F1F1F', '#7A0019', '#D9480F', '#B7791F', '#C8102E', '#E57384', '#F2B8C0', '#CFCFCF'][i]} />)}</Bar></BarChart>
          </ResponsiveContainer>
        </Section>
        <Section title="Upcoming partner distributions (next 7 days)" note="From the distribution calendar; cancelled events shown separately.">
          <ResponsiveContainer width="100%" height={240}>
            <BarChart data={activity.data || []}><CartesianGrid strokeDasharray="3 3" vertical={false} /><XAxis dataKey={d => d.date.slice(5) + ' ' + d.weekday} tick={{ fontSize: 12 }} /><YAxis /><Tooltip /><Legend />
              <Bar dataKey="distributions" stackId="a" fill="#C8102E" name="Distributions" /><Bar dataKey="cancelled" stackId="a" fill="#c9c2b6" name="Cancelled" /><Bar dataKey="withCooler" fill="#2f5f8a" name="…with cooler" /></BarChart>
          </ResponsiveContainer>
        </Section>
        <Section title="Proposed allocation by partner (top 12, est. lbs)">
          <ResponsiveContainer width="100%" height={240}>
            <BarChart data={byPartner}><CartesianGrid strokeDasharray="3 3" vertical={false} /><XAxis dataKey="partner" tick={{ fontSize: 12 }} /><YAxis /><Tooltip /><Bar dataKey="lbs" fill="#C8102E" name="Est. lbs" /></BarChart>
          </ResponsiveContainer>
        </Section>
        <Section title="Proposed allocation by transportation method (est. lbs)">
          <ResponsiveContainer width="100%" height={240}>
            <BarChart data={byTransport} layout="vertical" margin={{ left: 60 }}><CartesianGrid strokeDasharray="3 3" horizontal={false} /><XAxis type="number" /><YAxis type="category" dataKey="method" width={170} tick={{ fontSize: 12 }} /><Tooltip />
              <Bar dataKey="lbs" name="Est. lbs">{byTransport.map(d => <Cell key={d.key} fill={TRANSPORT[d.key].color} />)}</Bar></BarChart>
          </ResponsiveContainer>
        </Section>
      </div>

      <Section title="Unmatched urgent inventory and causes">
        {causes.length === 0 ? <div className="muted">No unmatched urgent stock under the current filters and settings.</div> :
          <table><thead><tr><th>Cause</th><th>Est. lbs</th></tr></thead><tbody>{causes.map(c => <tr key={c.cause}><td>{c.cause}</td><td>{fmt(c.lbs)}</td></tr>)}</tbody></table>}
      </Section>

      <Section title="Top-priority pallets" right={<button className="btn secondary" onClick={() => go('inventory')}>Open full list</button>}>
        <div className="table-wrap"><table>
          <thead><tr><th>#</th><th>Pallet</th><th>Item</th><th>Location</th><th>Urgency</th><th>Days left</th><th>Evidence</th><th>Avail. cases</th><th>Est. lbs</th><th>Next action</th><th></th></tr></thead>
          <tbody>{fp.filter(a => a.tier !== 'ROUTINE').slice(0, 15).map(a => (
            <tr key={a.pallet.palletId}>
              <td>{a.rank}</td><td><b>{a.pallet.palletId}</b></td><td>{a.pallet.itemDescription}</td><td>{a.pallet.location}</td><td><Tier t={label(a)} /></td>
              <td>{a.daysLeft ?? '?'}</td><td><Evidence e={a.evidenceType} /></td><td>{a.availableCases}</td><td>{fmt(a.availableLbsEstimate)}</td><td className="small">{a.nextAction}</td>
              <td>{URGENT.includes(label(a)) && a.availableCases > 0 && <button className="btn secondary" onClick={() => go('matching', a.pallet.palletId)}>Match</button>}</td>
            </tr>))}</tbody>
        </table></div>
      </Section>
    </div>
  )
}

export function tierLabel(t) {
  return { STAFF_REVIEW: 'Staff review required', CRITICAL: 'Critical', HIGH: 'High', ELEVATED: 'Elevated', ROUTINE: 'Routine', UNKNOWN: 'Unknown' }[t] || t
}
function tierKey(l) {
  return { 'Staff review required': 'STAFF_REVIEW', Critical: 'CRITICAL', High: 'HIGH', Elevated: 'ELEVATED', Routine: 'ROUTINE', Unknown: 'UNKNOWN' }[l]
}

function buildAlerts({ fp, review, noDate, unmatched, lines, meta, settings }) {
  const out = []
  const stale = Math.round((new Date(settings.date) - new Date(meta.snapshotDate)) / 86400000)
  if (stale > 0) out.push({ level: 'warn', text: `Inventory export is ${stale} day(s) older than the analysis date. Quantities and commitments may have changed: pull a fresh Primarius export before acting.` })
  const crit = fp.filter(a => a.tier === 'CRITICAL' && a.availableCases > 0)
  if (crit.length) out.push({ level: 'error', text: `${crit.length} critical pallet(s) with uncommitted stock need placing today: ${crit.slice(0, 6).map(a => a.pallet.palletId + ' ' + a.pallet.itemDescription).join(', ')}${crit.length > 6 ? '…' : ''}` })
  if (review.length) out.push({ level: 'warn', text: `${review.length} pallet(s) are at or past their date (label or estimate). Hold for an authorized staff check; the system makes no safety call.` })
  if (noDate.length) out.push({ level: 'info', text: `${noDate.length} pallet(s) have no label date and no estimate (mostly non-food): they are not ranked by shelf life.` })
  const sorted = fp.filter(a => a.pallet.sortedOn && a.daysLeft !== null && a.daysLeft <= 2)
  if (sorted.length) out.push({ level: 'warn', text: `${sorted.length} sorted box(es) have ≤2 days left even though their received date is recent (sorting resets the received date, not the shelf life): ${sorted.map(a => a.pallet.palletId).join(', ')}` })
  const ded = new Set(lines.filter(l => l.transportClass === 'DEDICATED').map(l => l.partnerId + ' ' + l.tripDate))
  if (ded.size) out.push({ level: 'warn', text: `${ded.size} dedicated trip(s) would be needed: ${[...ded].join(', ')}. Check the Transportation Planner for consolidation options.` })
  if (unmatched.length) out.push({ level: 'error', text: `${unmatched.length} urgent pallet(s) still have unplaced stock. See the escalation queue in the Joint Allocation Optimizer.` })
  if (!out.length) out.push({ level: 'ok', text: 'No alerts for the current filters.' })
  return out
}
