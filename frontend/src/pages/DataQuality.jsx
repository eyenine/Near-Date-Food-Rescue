import React, { useState } from 'react'
import { useApi, Section, Loading, ErrorBox } from '../ui.jsx'
import { api, qs } from '../api.js'

const PRESETS = [
  'Which pallets should we review this morning?',
  'Which partner can distribute this bread tomorrow?',
  'Why was the top partner ranked first for PID487623?',
  'How much urgent inventory remains unmatched?',
  'Which recommendations require refrigeration verification?',
  'Which urgent pallets can be added to existing deliveries?',
  'Which partners could collect food themselves?',
  'Why does this allocation require a dedicated trip?',
  'What happens if a partner declines its offer?',
  'Draft an offer for approved allocations',
]

export default function DataQuality({ settings }) {
  const dq = useApi('/data-quality' + qs(settings))
  const [q, setQ] = useState('')
  const [ans, setAns] = useState(null)
  const ask = async (question) => {
    setQ(question)
    try { setAns(await api.get('/assistant' + qs(settings, { question }))) } catch (e) { setAns({ answer: e.message, mode: 'error', sources: [] }) }
  }
  return (
    <div>
      <Section title="Rescue assistant (rule-based)" note="This is a deterministic guided-question interface, not a connected language model. It only reads results from the urgency, matching, transport and allocation engines, so it cannot invent inventory, capacity, transport or safety decisions.">
        <div className="row" style={{ marginBottom: 8 }}>{PRESETS.map(p => <button key={p} className="btn secondary" onClick={() => ask(p)}>{p}</button>)}</div>
        <div className="row"><input style={{ flex: 1 }} value={q} onChange={e => setQ(e.target.value)} placeholder="Ask about pallets, partners, transport or offers (e.g. why PID487481)" onKeyDown={e => e.key === 'Enter' && ask(q)} /><button className="btn" onClick={() => ask(q)}>Ask</button></div>
        {ans && <div style={{ marginTop: 10 }}><div className="small muted">Mode: {ans.mode} · sources: {ans.sources.join(', ')}</div><div className="answer">{ans.answer}</div></div>}
      </Section>
      {dq.loading && <Loading what="data quality" />}
      <ErrorBox error={dq.error} />
      {dq.data && <Section title="Data quality and explainability" note={`Source: ${dq.data.source} · snapshot ${dq.data.snapshotDate} 06:30 (static Primarius export) · rows ${Object.entries(dq.data.rowCounts).map(([k, v]) => k + ' ' + v).join(', ')}`}>
        {dq.data.loadIssues.map((x, i) => <div key={i} className="alert warn">{x}</div>)}
        <table><thead><tr><th>Check</th><th>Level</th><th>Count</th><th>What it means</th><th>Examples</th></tr></thead>
          <tbody>{dq.data.items.map(it => <tr key={it.check}><td><b>{it.check}</b></td><td><span className={'badge ' + ({ ok: 'st-ok', warning: 'st-cond', error: 'tier-critical', info: 'st-neutral' }[it.level])}>{it.level}</span></td><td>{it.count}</td><td className="small">{it.detail}</td><td className="small" style={{ maxWidth: 380 }}>{it.examples.slice(0, 12).join(', ')}{it.examples.length > 12 ? ` … (+${it.examples.length - 12})` : ''}</td></tr>)}</tbody></table>
      </Section>}
      <Section title="Assumptions and rules in force">
        <ul className="tight small">
          <li>available_cases = max(0, cases_on_hand − cases_on_open_orders) − cases held by active local offers. Open orders are never touched.</li>
          <li>Pounds for uncommitted stock = lbs × available ÷ cases_on_hand (estimate; the export only has pallet weight).</li>
          <li>Days left: label date − analysis date when a label is recorded; otherwise est_days_left (category estimate, illustrative) minus days since the snapshot. Neither is a food-safety rule.</li>
          <li>Urgency tiers: ≤0 staff review · 1 critical · 2 high · 3–5 elevated · &gt;5 routine · no date unknown. Staff-review and unknown pallets are never auto-matched.</li>
          <li>Mandatory partner checks: a non-cancelled distribution inside the window; cooler for refrigerated, freezer for frozen, cold pallets &gt; 0; partner not marked 'no' for unplanned loads; remaining known storage and truck capacity.</li>
          <li>Transport evidence: staff-entered trucks/pickups, then portal orders (p3_orders) with a delivery/pickup date before the distribution, then ZIP/town grouping. No distances, routes or costs are calculated.</li>
          <li>Food preferences are not in the exports and are not evaluated.</li>
        </ul>
      </Section>
    </div>
  )
}
