import React, { useEffect, useMemo, useState } from 'react'
import { useApi, Section, Loading, ErrorBox, Tier, Evidence, Transport, Status, fmt } from '../ui.jsx'
import { api, qs } from '../api.js'
import { tierLabel } from './Overview.jsx'

const FACTOR_COLORS = { timing: '#C8102E', transport: '#6b4fa3', capacity: '#2f5f8a', proximity: '#c98a12' }

export function ScoreBar({ m }) {
  return (
    <div>
      <div className="bar">{Object.entries(m.scoreBreakdown).map(([k, v]) => <div key={k} title={`${k}: ${v} pts (weight ${m.weightsUsed[k]}%)`} style={{ width: v + '%', background: FACTOR_COLORS[k] }} />)}</div>
      <div className="small muted" style={{ marginTop: 3 }}>{Object.entries(m.scoreBreakdown).map(([k, v]) => `${k} ${v} (w ${m.weightsUsed[k]}%)`).join(' · ')}</div>
    </div>
  )
}

export async function createOfferFrom(pallet, m, cases) {
  return api.post('/offers', {
    palletId: pallet.palletId, itemDescription: pallet.itemDescription, category: pallet.category, storage: pallet.storage, location: pallet.location,
    partnerId: m.partnerId, partnerLabel: m.partnerLabel, cases, estLbs: pallet.lbs && pallet.casesOnHand ? pallet.lbs * cases / pallet.casesOnHand : null,
    distributionDate: m.nextDistributionDate || m.distributionDate, transportEvidence: m.transportEvidence, transportClass: m.transportClass,
    transportLabel: m.transportLabel, tripDate: m.tripDate, demo: true,
  })
}

export default function PartnerMatching({ settings, go, focusPallet, setFocusPallet }) {
  const pallets = useApi('/pallets' + qs(settings))
  const urgent = useMemo(() => (pallets.data || []).filter(a => ['CRITICAL', 'HIGH', 'ELEVATED'].includes(a.tier) && a.availableCases > 0), [pallets.data])
  const sel = focusPallet && urgent.find(a => a.pallet.palletId === focusPallet) ? focusPallet : urgent[0]?.pallet.palletId
  const matches = useApi(sel ? `/pallets/${sel}/matches` + qs(settings) : null)
  const [msg, setMsg] = useState(null)
  const [showExcluded, setShowExcluded] = useState(false)
  useEffect(() => { setMsg(null) }, [sel])

  if (pallets.loading && !pallets.data) return <Loading what="pallets" />
  if (pallets.error) return <ErrorBox error={pallets.error} />
  const d = matches.data
  const usable = d ? d.matches.filter(m => m.status !== 'EXCLUDED') : []
  const excluded = d ? d.matches.filter(m => m.status === 'EXCLUDED') : []

  const offer = async (m) => {
    try {
      const o = await createOfferFrom(d.pallet.pallet, m, m.recommendedCases)
      setMsg({ level: 'ok', text: `Offer ${o.id} created for ${m.partnerId} (${o.cases} cases held locally, status: verification required). Open the Offer & Approval Center to verify and approve.` })
      matches.reload()
    } catch (e) { setMsg({ level: 'error', text: e.message }) }
  }

  return (
    <div className="split">
      <Section title={`Urgent pallets with free stock (${urgent.length})`} note="Critical, high and elevated tiers. Staff-review and unknown-date pallets are never auto-matched.">
        <div style={{ maxHeight: 760, overflow: 'auto' }}>
          {urgent.map(a => (
            <div key={a.pallet.palletId} className={'list-item ' + (a.pallet.palletId === sel ? 'sel' : '')} onClick={() => setFocusPallet(a.pallet.palletId)}>
              <div className="row"><b>{a.pallet.palletId}</b><Tier t={tierLabel(a.tier)} /><span className="small muted">{a.daysLeft}d · {a.pallet.storage}</span></div>
              <div className="small">{a.pallet.itemDescription} · {a.availableCases} cases · ~{fmt(a.availableLbsEstimate)} lbs</div>
            </div>))}
        </div>
      </Section>
      <div>
        {matches.loading && <Loading what="matches" />}
        <ErrorBox error={matches.error} />
        {msg && <div className={'alert ' + msg.level}>{msg.text} {msg.level === 'ok' && <button className="btn secondary" onClick={() => go('offers')}>Go to offers</button>}</div>}
        {d && <>
          <Section title={`${d.pallet.pallet.palletId} · ${d.pallet.pallet.itemDescription}`}>
            <div className="kv">
              <div>Urgency</div><div><Tier t={tierLabel(d.pallet.tier)} /> {d.pallet.daysLeft} day(s) left · <Evidence e={d.pallet.evidenceType} /> {d.pallet.evidenceText}</div>
              <div>Storage / location</div><div>{d.pallet.pallet.storage} · {d.pallet.pallet.location}</div>
              <div>Available</div><div>{d.pallet.availableCases} uncommitted cases (~{fmt(d.pallet.availableLbsEstimate)} lbs, estimate) of {d.pallet.pallet.casesOnHand} on hand; {d.pallet.pallet.casesOnOpenOrders} on open orders untouched</div>
              <div>Operational window</div><div>{settings.date} → {d.windowEnd} (rescue window {settings.window} day(s), capped by days left)</div>
              {d.declinedPartners.length > 0 && <><div>Declined</div><div>{d.declinedPartners.join(', ')} declined an offer for this pallet and are excluded; alternatives below.</div></>}
            </div>
          </Section>
          <Section title={`Top candidate partners (${usable.length} pass the mandatory checks)`} note="Score = operational heuristic out of 100 (timing 35, transport 30, capacity/demand 20, ZIP grouping 15; unavailable factors re-normalised). It is not a probability of success. Mandatory checks are never overridden by score.">
            <div className="pill-legend"><Transport c="EXISTING_DELIVERY" /><Transport c="SELF_PICKUP" /><Transport c="CONSOLIDATED" /><Transport c="DEDICATED" /><Transport c="UNKNOWN" /></div>
            {usable.length === 0 && <div className="alert warn">No partner passes every mandatory check in this window. See exclusions below and the escalation queue in the Joint Allocation Optimizer.</div>}
            {usable.slice(0, 5).map((m, i) => (
              <div key={m.partnerId} className={'partner-card ' + (i === 0 ? 'top' : '')}>
                <div className="row" style={{ justifyContent: 'space-between' }}>
                  <div className="row"><span className="score">{m.score}</span><div><b>{i + 1}. {m.partnerLabel} ({m.partnerId})</b><div className="small muted">{m.partnerType} · {m.town} {m.zip}</div></div></div>
                  <div className="row"><Status s={m.status} /><Transport c={m.transportClass} />
                    <button className="btn" onClick={() => offer(m)}>Create offer ({m.recommendedCases} cases)</button></div>
                </div>
                <ScoreBar m={m} />
                <div className="kv" style={{ marginTop: 8 }}>
                  <div>Next distribution</div><div>{m.nextDistributionDate} ({m.daysUntilDistribution === 0 ? 'today' : `in ${m.daysUntilDistribution} day(s)`}) · {m.distributionType}{m.startTime ? ' ' + m.startTime : ''}{m.expectedHouseholds ? ` · ${m.expectedHouseholds} households` : ''}</div>
                  <div>Storage</div><div>{m.storageEvidence}</div>
                  <div>Capacity evidence</div><div>{m.capacityEvidence}</div>
                  <div>Transportation</div><div>{m.transportEvidence} <span className="muted small">[source: {m.transportSource}]</span>{/SYNTHETIC/i.test(m.transportSource || '') && <span className="syn-tag">SYNTHETIC</span>}</div>
                  <div>Geography</div><div>{m.geographicEvidence || 'n/a'} <span className="muted small">(ZIP/town grouping only; no addresses or road distances in the exports)</span></div>
                  <div>Suggested quantity</div><div><b>{m.recommendedCases} cases</b> (~{fmt(m.recommendedLbs)} lbs est.), limited by uncommitted stock and known capacity</div>
                  <div>Why this partner?</div><div>{m.explanation}</div>
                  {m.conditions.length > 0 && <><div>Conditions</div><div><ul className="tight">{m.conditions.map((c, k) => <li key={k}>{c}</li>)}</ul></div></>}
                  {m.missingInfo.length > 0 && <><div>Missing information</div><div className="small">{m.missingInfo.join('; ')}</div></>}
                  <div>Required verification</div><div className="small">{m.verification.join('; ')}</div>
                </div>
              </div>))}
          </Section>
          <Section title={`Why other partners were excluded (${excluded.length})`} right={<button className="btn secondary" onClick={() => setShowExcluded(!showExcluded)}>{showExcluded ? 'Hide' : 'Show'} details</button>}>
            <div className="row">{Object.entries(d.exclusionSummary).map(([k, v]) => <span key={k} className="badge st-excl">{k}: {v}</span>)}</div>
            {showExcluded && <div className="table-wrap" style={{ marginTop: 10 }}><table><thead><tr><th>Partner</th><th>Type</th><th>Town</th><th>Reasons</th></tr></thead>
              <tbody>{excluded.map(m => <tr key={m.partnerId}><td>{m.partnerId}</td><td>{m.partnerType}</td><td>{m.town}</td><td className="small">{m.exclusionReasons.join('; ')}</td></tr>)}</tbody></table></div>}
          </Section>
        </>}
      </div>
    </div>
  )
}
