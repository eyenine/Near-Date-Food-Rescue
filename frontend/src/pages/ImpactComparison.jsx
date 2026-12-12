import React from 'react'
import { BarChart, Bar, XAxis, YAxis, Tooltip, ResponsiveContainer, CartesianGrid, Legend } from 'recharts'
import { useApi, Section, Loading, ErrorBox, fmt, Tier } from '../ui.jsx'
import { qs } from '../api.js'
import { Controls } from './AllocationPlanner.jsx'

const ROWS = [
  ['urgentLbsAllocatedEst', 'Potentially allocated urgent lbs (est.)', 'high'],
  ['urgentPalletsReached', 'Urgent pallets allocated', 'high'],
  ['criticalHighPalletsReached', 'Critical/high pallets allocated', 'high'],
  ['urgentCoveragePct', 'Allocation coverage of urgent lbs (%)', 'high'],
  ['urgentLbsUnallocatedEst', 'Unallocated urgent lbs (est.)', 'low'],
  ['existingTripsUsed', 'Existing MCFB deliveries used', 'high'],
  ['selfPickupsUsed', 'Partner self-pickups used', 'high'],
  ['consolidatedStops', 'Consolidated stops (to confirm)', null],
  ['dedicatedTripsRequired', 'Additional dedicated trips required', 'low'],
  ['unknownTransport', 'Trips with unknown transportation', 'low'],
  ['proposedLines', 'Lines with complete data', 'high'],
  ['conditionalLines', 'Conditional lines', 'low'],
]

function Compare({ a, b, aName, bName, rows }) {
  return (
    <table className="compare-table"><thead><tr><th>Metric</th><th>{aName}</th><th>{bName}</th><th>Difference (B − A)</th></tr></thead>
      <tbody>{rows.map(([k, label, better]) => {
        const va = a[k], vb = b[k], diff = Math.round((vb - va) * 10) / 10
        const bWins = better === 'high' ? vb > va : better === 'low' ? vb < va : false
        const aWins = better === 'high' ? va > vb : better === 'low' ? va < vb : false
        return <tr key={k}><td>{label}</td><td className={aWins ? 'win' : ''}>{fmt(va)}</td><td className={bWins ? 'win' : ''}>{fmt(vb)}</td><td>{diff > 0 ? '+' : ''}{diff}</td></tr>
      })}</tbody></table>)
}

export default function ImpactComparison({ settings, setSettings }) {
  const cmp = useApi('/compare' + qs(settings))
  const d = cmp.data
  return (
    <div>
      <Controls settings={settings} setSettings={setSettings} />
      <div className="alert warn">Scenario simulator. All figures are <b>modelled</b> on the sample exports under identical inventory, eligibility, capacity, window and processing limits: potentially rescuable pounds, modelled allocation improvement and modelled trips. They are not measured food-waste reduction, fuel or cost savings, and the baselines do not capture everything staff actually know or do.</div>
      {cmp.loading && <Loading what="comparison" />}
      <ErrorBox error={cmp.error} />
      {d && <>
        <Section title="1. Transport-aware vs partner-only matching" note="A: ranks partners on timing and capacity only (storage, timing, capacity and urgency checks identical). B: same checks, plus transportation readiness and ZIP grouping, and lets later pallets join trips the plan already needs.">
          <div className="grid g2">
            <Compare a={d.transportComparison.partnerOnly} b={d.transportComparison.joint} aName="A: partner-only" bName="B: joint (proposed)" rows={settings.demo ? [...ROWS, ['estDedicatedKm', 'Dedicated-trip km, SYNTHETIC straight-line round trips', 'low']] : ROWS} />
            <ResponsiveContainer width="100%" height={300}>
              <BarChart data={['existingTripsUsed', 'selfPickupsUsed', 'consolidatedStops', 'dedicatedTripsRequired', 'unknownTransport'].map(k => ({ m: ROWS.find(r => r[0] === k)[1].replace(' (to confirm)', ''), A: d.transportComparison.partnerOnly[k], B: d.transportComparison.joint[k] }))} layout="vertical" margin={{ left: 80 }}>
                <CartesianGrid strokeDasharray="3 3" horizontal={false} /><XAxis type="number" allowDecimals={false} /><YAxis type="category" dataKey="m" width={190} tick={{ fontSize: 12 }} /><Tooltip /><Legend />
                <Bar dataKey="A" fill="#9a9a94" name="A: partner-only" /><Bar dataKey="B" fill="#C8102E" name="B: joint" />
              </BarChart>
            </ResponsiveContainer>
          </div>
          {settings.demo
            ? <div className="small muted"><span className="syn-tag">SYNTHETIC</span> Dedicated-trip km are straight-line round trips from an assumed warehouse point to approximate ZIP centroids. They illustrate the direction of the effect only: not road distance, fuel or cost. With the demo switch off, no distance is estimated.</div>
            : <div className="small muted">Distance and cost are not estimated: no addresses, coordinates, vehicle costs or routes exist in the exports.</div>}
        </Section>

        <Section title="2. Shelf-life-aware vs oldest-first prioritisation" note="Same joint matching; only the processing order differs. Set a daily processing capacity (e.g. 15 pallets) to see the effect of ordering when staff cannot handle every pallet.">
          <div className="grid g2">
            <table className="compare-table"><thead><tr><th>Metric</th><th>Oldest donation date first</th><th>Oldest received date first</th><th>Shelf-life-aware (proposed)</th></tr></thead>
              <tbody>{ROWS.slice(0, 5).map(([k, label]) => <tr key={k}><td>{label}</td><td>{fmt(d.dateComparison.donationDateFirst[k])}</td><td>{fmt(d.dateComparison.receivedDateFirst[k])}</td><td className="win">{fmt(d.dateComparison.shelfLifeAware[k])}</td></tr>)}</tbody></table>
            <div className="alert info">With unlimited processing capacity every ordering eventually reaches the same urgent pallets, so differences are small. Set a daily processing capacity (for example 15 pallets) to model a busy morning: oldest-first then spends staff time on long-life stock donated in August while bread and produce run out.</div>
          </div>
        </Section>

        <div className="grid g2">
          <Section title="Where donation-date-first goes wrong" note={`Routine (long shelf life) pallets that oldest-first would handle within the first ${settings.maxPallets || 20} picks.`}>
            <div className="table-wrap" style={{ maxHeight: 360 }}><table><thead><tr><th>Pallet</th><th>Item</th><th>Donated</th><th>Days left</th><th>Oldest-first rank</th><th>Proposed rank</th></tr></thead>
              <tbody>{d.dateComparison.donationFirstPicksThatAreRoutine.map(r => <tr key={r.palletId}><td>{r.palletId}</td><td>{r.item}</td><td>{r.donationDate}</td><td>{r.daysLeft}</td><td>{r.donationRank}</td><td>{r.proposedRank}</td></tr>)}</tbody></table></div>
          </Section>
          <Section title="Sorted boxes: dates that mislead" note="Sorting creates a new item (M5500 → M3000) with a new received date but keeps the donation date. Shelf life is not reset.">
            <div className="table-wrap" style={{ maxHeight: 360 }}><table><thead><tr><th>Pallet</th><th>Donated</th><th>Received / sorted</th><th>Days left</th><th>Urgency</th><th>Received-FIFO rank</th><th>Proposed rank</th></tr></thead>
              <tbody>{d.dateComparison.sortedItems.map(r => <tr key={r.palletId}><td>{r.palletId}</td><td>{r.donationDate}</td><td>{r.receivedDate}</td><td>{r.daysLeft}</td><td><Tier t={r.tier} /></td><td>{r.receivedRank ?? 'n/a (not in pool)'}</td><td>{r.proposedRank ?? 'staff review'}</td></tr>)}</tbody></table></div>
          </Section>
        </div>
        <Section title="Urgent pallets: proposed rank vs oldest-first rank">
          <div className="table-wrap" style={{ maxHeight: 400 }}><table><thead><tr><th>Pallet</th><th>Item</th><th>Urgency</th><th>Days left</th><th>Donated</th><th>Proposed rank</th><th>Donation-first rank</th><th>Received-first rank</th><th>Rank change</th></tr></thead>
            <tbody>{d.dateComparison.rankChanges.map(r => <tr key={r.palletId}><td>{r.palletId}</td><td>{r.item}</td><td><Tier t={r.tier} /></td><td>{r.daysLeft}</td><td>{r.donationDate}</td><td>{r.proposedRank}</td><td>{r.donationRank}</td><td>{r.receivedRank}</td><td>{r.donationRank - r.proposedRank > 0 ? '▲ ' + (r.donationRank - r.proposedRank) : r.donationRank - r.proposedRank}</td></tr>)}</tbody></table></div>
        </Section>
      </>}
    </div>
  )
}
