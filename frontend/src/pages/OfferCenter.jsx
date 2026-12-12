import React, { useEffect, useState } from 'react'
import { useApi, Section, Loading, ErrorBox, Transport, Status, fmt } from '../ui.jsx'
import { api, qs } from '../api.js'
import { createOfferFrom } from './PartnerMatching.jsx'

const ACTION_LABEL = {
  VERIFICATION_REQUIRED: 'Send back to verification', STAFF_APPROVED: 'Approve (staff)', DRAFT_PREPARED: 'Prepare draft',
  OFFER_SENT: 'Record: sent manually', ACCEPTED: 'Record: accepted', DECLINED: 'Record: declined', CANCELLED: 'Cancel / reject', FULFILLED: 'Record: fulfilled',
}

export default function OfferCenter({ settings, go }) {
  const offers = useApi('/offers')
  const audit = useApi('/offers/audit', [offers.data])
  const [selId, setSelId] = useState(null)
  const [edit, setEdit] = useState(null)
  const [msg, setMsg] = useState(null)
  const [alts, setAlts] = useState(null)
  const [tpl, setTpl] = useState(null)
  const list = offers.data?.offers || []
  const sel = list.find(o => o.id === selId) || list[list.length - 1]
  const statusMeta = Object.fromEntries((offers.data?.statuses || []).map(s => [s.id, s]))

  useEffect(() => { if (sel) setEdit({ ...sel }) ; setAlts(null) }, [sel?.id, sel?.updatedAt])
  useEffect(() => { if (offers.data && !tpl) setTpl(offers.data.templates) }, [offers.data])

  if (offers.loading && !offers.data) return <Loading what="offers" />
  if (offers.error) return <ErrorBox error={offers.error} />

  const save = async (patch) => {
    try { const o = await api.put('/offers/' + sel.id, patch || edit); setMsg({ level: 'ok', text: 'Saved.' }); offers.reload(); return o }
    catch (e) { setMsg({ level: 'error', text: e.message }) }
  }
  const move = async (status) => {
    try {
      if (edit && (edit.cases !== sel.cases || edit.body !== sel.body || edit.subject !== sel.subject || edit.responseDeadline !== sel.responseDeadline || edit.pickupDetails !== sel.pickupDetails || edit.staffNotes !== sel.staffNotes))
        await api.put('/offers/' + sel.id, edit)
      await api.post(`/offers/${sel.id}/status`, { status, note: status === 'DECLINED' || status === 'ACCEPTED' ? 'Recorded by staff (demo)' : '' })
      setMsg({ level: 'ok', text: `${sel.id}: ${ACTION_LABEL[status]}.` + (status === 'DECLINED' || status === 'CANCELLED' ? ` ${sel.cases} case(s) returned to the local pool.` : '') })
      offers.reload()
      if (status === 'DECLINED') loadAlts()
    } catch (e) { setMsg({ level: 'error', text: e.message }) }
  }
  const loadAlts = async () => {
    try { setAlts(await api.get(`/pallets/${sel.palletId}/matches` + qs(settings))) } catch (e) { setMsg({ level: 'error', text: e.message }) }
  }
  const altOffer = async (m) => {
    try { const o = await createOfferFrom(alts.pallet.pallet, m, Math.min(m.recommendedCases, sel.cases)); setSelId(o.id); setMsg({ level: 'ok', text: `Alternative offer ${o.id} created for ${m.partnerId}.` }); offers.reload() }
    catch (e) { setMsg({ level: 'error', text: e.message }) }
  }
  const copy = () => { navigator.clipboard?.writeText(`Subject: ${edit.subject}\n\n${edit.body}`); setMsg({ level: 'ok', text: 'Message copied. Paste it into email or text yourself; Nourish never sends it.' }) }
  const download = () => {
    const blob = new Blob([`Subject: ${edit.subject}\n\n${edit.body}\n`], { type: 'text/plain' })
    const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = `${sel.id}-${sel.partnerId}.txt`; a.click()
  }
  const allChecked = edit && Object.values(edit.checks || {}).every(Boolean)

  return (
    <div>
      <div className="alert info">Workflow: Suggested → Verification required → Staff approved → Draft prepared → Offer sent (manually recorded) → Accepted / Declined → Fulfilled. Every active offer holds its cases locally so the same stock cannot be offered twice; declined or cancelled offers release them. Messages are never sent by this tool. Offers created here are marked as demo records.</div>
      {msg && <div className={'alert ' + msg.level}>{msg.text}</div>}
      {list.length === 0 ? <Section title="No offers yet"><div>Create one from <button className="btn secondary" onClick={() => go('matching')}>Smart Partner Matching</button> or the <button className="btn secondary" onClick={() => go('allocation')}>Joint Allocation Optimizer</button>.</div></Section> :
        <div className="split">
          <Section title={`Offers (${list.length})`} right={<button className="btn secondary" onClick={async () => { await api.post('/offers/reset'); setSelId(null); offers.reload() }}>Reset demo</button>}>
            {[...list].reverse().map(o => (
              <div key={o.id} className={'list-item ' + (o.id === sel?.id ? 'sel' : '')} onClick={() => setSelId(o.id)}>
                <div className="row"><b>{o.id}</b><span className="badge st-neutral">{statusMeta[o.status]?.label || o.status}</span>{o.demo && <span className="badge st-cond">demo</span>}</div>
                <div className="small">{o.palletId} {o.itemDescription} → {o.partnerId} · {o.cases} cases</div>
              </div>))}
          </Section>
          {sel && edit && <div>
            <Section title={`${sel.id}: ${sel.palletId} → ${sel.partnerLabel || ''} (${sel.partnerId})`} right={<span className="badge st-neutral">{statusMeta[sel.status]?.label}</span>}>
              <div className="kv">
                <div>Food</div><div>{sel.itemDescription} · {sel.category} · {sel.storage} · {sel.location}</div>
                <div>Distribution date</div><div>{sel.distributionDate}</div>
                <div>Transport</div><div><Transport c={sel.transportClass} /> {sel.transportEvidence}</div>
                <div>Quantity (cases)</div><div><input type="number" min="1" value={edit.cases} disabled={!statusMeta[sel.status] || !['SUGGESTED', 'VERIFICATION_REQUIRED', 'STAFF_APPROVED', 'DRAFT_PREPARED'].includes(sel.status)} onChange={e => setEdit({ ...edit, cases: Number(e.target.value) })} style={{ width: 90 }} /> <span className="small muted">~{fmt(sel.estLbs)} lbs est. Changing an approved quantity sends it back to verification.</span></div>
                <div>Response deadline</div><div><input type="datetime-local" value={edit.responseDeadline || ''} onChange={e => setEdit({ ...edit, responseDeadline: e.target.value })} /> <span className="small muted">staff-selected</span></div>
                <div>Pickup / delivery details</div><div><input value={edit.pickupDetails || ''} onChange={e => setEdit({ ...edit, pickupDetails: e.target.value })} style={{ width: '100%' }} /></div>
                <div>Staff notes</div><div><input value={edit.staffNotes || ''} onChange={e => setEdit({ ...edit, staffNotes: e.target.value })} style={{ width: '100%' }} /></div>
              </div>
            </Section>
            <Section title="Staff verification (required before approval)" note="These are human checks. Nourish does not decide food safety.">
              {Object.entries(edit.checks || {}).map(([k, v]) => <label key={k} className="row" style={{ marginBottom: 4 }}>
                <input type="checkbox" checked={!!v} disabled={!['SUGGESTED', 'VERIFICATION_REQUIRED', 'STAFF_APPROVED', 'DRAFT_PREPARED'].includes(sel.status)} onChange={async e => { const checks = { ...edit.checks, [k]: e.target.checked }; setEdit({ ...edit, checks }); await save({ checks }) }} />{k}</label>)}
            </Section>
            <Section title="Partner message draft (editable)" right={<div className="row"><button className="btn secondary" onClick={async () => { await api.post(`/offers/${sel.id}/regenerate`); offers.reload() }}>Regenerate from template</button><button className="btn secondary" onClick={copy}>Copy message</button><button className="btn secondary" onClick={download}>Download .txt</button></div>}>
              <input value={edit.subject || ''} onChange={e => setEdit({ ...edit, subject: e.target.value })} style={{ width: '100%', marginBottom: 6, fontWeight: 600 }} />
              <textarea rows={13} value={edit.body || ''} onChange={e => setEdit({ ...edit, body: e.target.value })} />
              <div className="small muted">Sending is manual: copy into your email or phone script, send it yourself, then record it below.</div>
            </Section>
            <Section title="Actions">
              <div className="row">
                <button className="btn secondary" onClick={() => save()}>Save edits</button>
                {(statusMeta[sel.status]?.next || []).map(s => <button key={s} className={'btn ' + (s === 'DECLINED' || s === 'CANCELLED' ? 'danger' : s === 'VERIFICATION_REQUIRED' ? 'warn' : '')} disabled={s === 'STAFF_APPROVED' && !allChecked} onClick={() => move(s)}>{ACTION_LABEL[s]}</button>)}
                {(sel.status === 'DECLINED' || sel.status === 'CANCELLED') && <button className="btn" onClick={loadAlts}>Show alternative partners</button>}
              </div>
              {!allChecked && (statusMeta[sel.status]?.next || []).includes('STAFF_APPROVED') && <div className="small muted" style={{ marginTop: 6 }}>Tick every verification check to enable approval.</div>}
            </Section>
            {alts && <Section title={`Alternatives for ${sel.palletId} (declined partners excluded)`}>
              {alts.matches.filter(m => m.status !== 'EXCLUDED').slice(0, 5).map(m => <div key={m.partnerId} className="partner-card"><div className="row" style={{ justifyContent: 'space-between' }}>
                <div><b>{m.partnerId}</b> {m.partnerLabel} · score {m.score} · {m.nextDistributionDate} · <Transport c={m.transportClass} /> <Status s={m.status} /></div>
                <button className="btn" onClick={() => altOffer(m)}>Offer {Math.min(m.recommendedCases, sel.cases)} cases</button></div>
                <div className="small">{m.explanation}</div></div>)}
              {alts.matches.filter(m => m.status !== 'EXCLUDED').length === 0 && <div className="alert warn">No other eligible partner in the window: escalate (mobile market, other food banks, manual review).</div>}
            </Section>}
          </div>}
        </div>}
      <Section title="Message template" note="Placeholders: [Partner Name] [Quantity] [Food Category] [Item] [Date] [Transport] [Pickup] [Deadline] [Handling] [Pallet]">
        {tpl && <>
          <input value={tpl.subject} onChange={e => setTpl({ ...tpl, subject: e.target.value })} style={{ width: '100%', marginBottom: 6 }} />
          <textarea rows={10} value={tpl.body} onChange={e => setTpl({ ...tpl, body: e.target.value })} />
          <button className="btn secondary" onClick={async () => { await api.put('/offers/templates', tpl); setMsg({ level: 'ok', text: 'Template saved. New drafts use it.' }) }}>Save template</button>
        </>}
      </Section>
      <Section title="Audit trail (local staff decisions)">
        <div className="table-wrap" style={{ maxHeight: 300 }}><table><thead><tr><th>Time</th><th>Offer</th><th>Pallet</th><th>Partner</th><th>Action</th><th>From → To</th><th>Note</th></tr></thead>
          <tbody>{[...(audit.data || [])].reverse().map((a, i) => <tr key={i}><td className="small">{a.at}</td><td>{a.offerId}</td><td>{a.palletId}</td><td>{a.partnerId}</td><td>{a.action}</td><td className="small">{a.from || ''} → {a.to || ''}</td><td className="small">{a.note}</td></tr>)}</tbody></table></div>
      </Section>
    </div>
  )
}
