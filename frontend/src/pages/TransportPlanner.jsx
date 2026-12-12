import React, { useMemo, useState } from 'react'
import { useApi, Section, Loading, ErrorBox, Transport, Status, fmt, TRANSPORT } from '../ui.jsx'
import { api, qs } from '../api.js'
import NetworkMap from './NetworkMap.jsx'

export default function TransportPlanner({ settings, meta }) {
  const tr = useApi('/transport' + qs(settings, { days: Math.max(3, settings.window + 1) }))
  const plan = useApi('/plan' + qs(settings), [tr.data])
  const [truck, setTruck] = useState({ date: settings.date, departureTime: '', stops: '', spareCapacityPallets: '', refrigerated: '', notes: '' })
  const [pick, setPick] = useState({ partnerId: '', date: settings.date, time: '', notes: '' })
  const [msg, setMsg] = useState(null)
  const geo = useApi(settings.demo ? '/geo' : null)

  const trips = useMemo(() => {
    const g = {}
    for (const l of plan.data?.lines || []) {
      const k = l.transportClass + '|' + l.partnerId + '|' + (l.tripDate || 'tbd')
      g[k] = g[k] || { cls: l.transportClass, partnerId: l.partnerId, partnerLabel: l.partnerLabel, zip: l.partnerZip, town: l.partnerTown, tripDate: l.tripDate, truckId: l.truckId, distributionDate: l.distributionDate, evidence: l.transportEvidence, source: l.transportSource, pallets: [], cases: 0, lbs: 0, cold: false, cond: false }
      g[k].pallets.push(l.palletId); g[k].cases += l.cases; g[k].lbs += l.estLbs || 0; g[k].cold ||= l.storage !== 'Dry'; g[k].cond ||= l.status === 'CONDITIONAL'
    }
    const order = Object.keys(TRANSPORT)
    return Object.values(g).sort((a, b) => order.indexOf(a.cls) - order.indexOf(b.cls) || String(a.tripDate).localeCompare(String(b.tripDate)) || a.zip.localeCompare(b.zip))
  }, [plan.data])

  const addTruck = async () => {
    try {
      await api.post('/transport/trucks', { date: truck.date, departureTime: truck.departureTime, stopPartnerIds: truck.stops.split(/[,\s]+/).filter(Boolean),
        spareCapacityPallets: truck.spareCapacityPallets === '' ? null : Number(truck.spareCapacityPallets),
        refrigerated: truck.refrigerated === '' ? null : truck.refrigerated === 'yes', notes: truck.notes })
      setMsg({ level: 'ok', text: 'Truck run saved (staff-entered). The allocation has been recalculated.' }); tr.reload()
    } catch (e) { setMsg({ level: 'error', text: e.message }) }
  }
  const addPickup = async () => {
    try { await api.post('/transport/pickups', pick); setMsg({ level: 'ok', text: 'Pickup confirmation saved (staff-entered).' }); tr.reload() }
    catch (e) { setMsg({ level: 'error', text: e.message }) }
  }
  const remove = async (id) => { await api.del('/transport/' + id); tr.reload() }

  if (tr.loading && !tr.data) return <Loading what="transport data" />
  if (tr.error) return <ErrorBox error={tr.error} />
  const d = tr.data
  const m = plan.data?.metrics

  return (
    <div>
      {settings.demo
        ? <div className="alert synthetic">The map below uses SYNTHETIC approximate ZIP centroids and an assumed warehouse point, because the exports have no addresses, coordinates or warehouse location. Lines are straight and schematic, never roads. Turn the demo switch off to see the real-data view (ZIP/town grouping only, no map).</div>
        : <div className="alert info">No map is drawn: the exports have no addresses, coordinates, warehouse location or road routes. Nourish uses ZIP/town grouping only and never presents it as a distance or route. Historical store pickups are shown as evidence, never as confirmed future trips.</div>}
      {msg && <div className={'alert ' + msg.level}>{msg.text}</div>}
      {m && <div className="kpis">
        <div className="kpi"><div className="kpi-value">{m.existingTripsUsed}</div><div className="kpi-label">Existing MCFB deliveries used</div></div>
        <div className="kpi purple"><div className="kpi-value">{m.selfPickupsUsed}</div><div className="kpi-label">Partner self-pickups</div></div>
        <div className="kpi amber"><div className="kpi-value">{m.consolidatedStops}</div><div className="kpi-label">Potential consolidated stops</div></div>
        <div className="kpi red"><div className="kpi-value">{m.dedicatedTripsRequired}</div><div className="kpi-label">Dedicated trips required</div></div>
        <div className="kpi gray"><div className="kpi-value">{m.unknownTransport}</div><div className="kpi-label">Transportation unknown (call partner)</div></div>
      </div>}

      {settings.demo && geo.data && <Section title="Schematic network map" note="Each line is one partner/trip in the current joint allocation, drawn from the assumed warehouse to the partner's approximate ZIP. Hover a line for details. Faint green loops are SYNTHETIC truck routes with known spare capacity.">
        <NetworkMap geo={geo.data} trips={trips} trucks={d.syntheticTruckRuns || []} partners={meta.partners} />
      </Section>}

      <Section title={settings.demo ? 'Transportation plan' : 'Transportation plan (fallback for a map)'} note="Each row is one partner/trip in the current joint allocation. Colours: green existing delivery, purple self-pickup, amber consolidated, red dedicated, gray unknown.">
        {plan.loading ? <Loading /> : <div className="table-wrap"><table>
          <thead><tr><th>Method</th><th>Trip by</th><th>Partner</th><th>ZIP / town</th><th>Distribution</th><th>Pallets</th><th>Cases</th><th>Est. lbs</th><th>Cold?</th><th>Evidence</th><th>Status</th></tr></thead>
          <tbody>{trips.map((t, i) => <tr key={i}>
            <td><Transport c={t.cls} /></td><td>{t.tripDate || 'to arrange'}{t.truckId && <div className="small">{t.truckId}</div>}</td><td><b>{t.partnerId}</b><div className="small muted">{t.partnerLabel}</div></td>
            <td>{t.zip} {t.town}</td><td>{t.distributionDate}</td><td className="small">{t.pallets.join(', ')}</td><td>{t.cases}</td><td>{fmt(t.lbs)}</td><td>{t.cold ? 'yes' : 'no'}</td>
            <td className="small">{t.evidence} <span className="muted">[{t.source}]</span>{/SYNTHETIC/i.test(t.source || '') && <span className="syn-tag">SYNTHETIC</span>}</td><td><Status s={t.cond ? 'CONDITIONAL' : 'PROPOSED'} /></td></tr>)}</tbody>
        </table></div>}
      </Section>

      <div className="grid g2">
        <Section title="Staff input: confirm a truck run" note="Kept in state/transport-inputs.json, separate from the exports. Spare capacity is enforced as a hard limit; leave blank if unknown (recommendations stay conditional).">
          <div className="filters">
            <label>Date<input type="date" value={truck.date} onChange={e => setTruck({ ...truck, date: e.target.value })} /></label>
            <label>Departs<input type="time" value={truck.departureTime} onChange={e => setTruck({ ...truck, departureTime: e.target.value })} /></label>
            <label>Stops (partner IDs)<input value={truck.stops} placeholder="P-041, P-014" onChange={e => setTruck({ ...truck, stops: e.target.value })} /></label>
            <label>Spare pallets<input type="number" min="0" step="0.5" value={truck.spareCapacityPallets} onChange={e => setTruck({ ...truck, spareCapacityPallets: e.target.value })} style={{ width: 90 }} /></label>
            <label>Refrigerated<select value={truck.refrigerated} onChange={e => setTruck({ ...truck, refrigerated: e.target.value })}><option value="">unknown</option><option value="yes">yes</option><option value="no">no</option></select></label>
            <label>Notes<input value={truck.notes} onChange={e => setTruck({ ...truck, notes: e.target.value })} /></label>
            <button className="btn" onClick={addTruck}>Save truck run</button>
          </div>
        </Section>
        <Section title="Staff input: confirm a partner self-pickup">
          <div className="filters">
            <label>Partner<select value={pick.partnerId} onChange={e => setPick({ ...pick, partnerId: e.target.value })}><option value="">choose…</option>{meta.partners.map(p => <option key={p.id} value={p.id}>{p.id} · {p.type} · {p.town}</option>)}</select></label>
            <label>Date<input type="date" value={pick.date} onChange={e => setPick({ ...pick, date: e.target.value })} /></label>
            <label>Time<input type="time" value={pick.time} onChange={e => setPick({ ...pick, time: e.target.value })} /></label>
            <label>Notes<input value={pick.notes} onChange={e => setPick({ ...pick, notes: e.target.value })} /></label>
            <button className="btn" onClick={addPickup}>Save pickup</button>
          </div>
        </Section>
      </div>

      {settings.demo && (d.syntheticTruckRuns || []).length > 0 && <Section title={`SYNTHETIC truck runs in the window (${d.syntheticTruckRuns.length})`} note="Invented demo routes built around real scheduled deliveries in p3_orders, with an invented vehicle capacity and planned load. Spare pallets are enforced as a hard limit, exactly like a staff-entered run.">
        <div className="table-wrap" style={{ maxHeight: 320 }}><table><thead><tr><th>Run</th><th>Date</th><th>Departs</th><th>Stops</th><th>Spare pallets</th><th>Refrigerated</th><th>Note</th></tr></thead><tbody>
          {d.syntheticTruckRuns.map(t => <tr key={t.id}><td>{t.id}<span className="syn-tag">SYNTHETIC</span></td><td>{t.date}</td><td>{t.departureTime}</td><td className="small">{t.stopPartnerIds.join(', ')}</td><td>{t.spareCapacityPallets}</td><td>{t.refrigerated ? 'yes' : 'no'}</td><td className="small">{t.notes}</td></tr>)}
        </tbody></table></div>
      </Section>}

      <Section title="Staff-entered transport facts" right={(d.staffInputs.trucks.length + d.staffInputs.pickups.length) > 0 && <button className="btn secondary" onClick={async () => { await api.post('/transport/reset'); tr.reload() }}>Clear all</button>}>
        {d.staffInputs.trucks.length + d.staffInputs.pickups.length === 0 ? <div className="muted">None yet. Everything above is inferred from the exports only.</div> :
          <table><thead><tr><th>ID</th><th>Type</th><th>Date</th><th>Details</th><th>Entered</th><th></th></tr></thead><tbody>
            {d.staffInputs.trucks.map(t => <tr key={t.id}><td>{t.id}</td><td>Truck run</td><td>{t.date} {t.departureTime}</td><td>Stops {t.stopPartnerIds.join(', ')} · spare {t.spareCapacityPallets ?? 'unknown'} pallets · refrigerated {t.refrigerated === null ? 'unknown' : t.refrigerated ? 'yes' : 'no'} {t.notes}</td><td className="small">{t.enteredAt}</td><td><button className="btn secondary" onClick={() => remove(t.id)}>Remove</button></td></tr>)}
            {d.staffInputs.pickups.map(p => <tr key={p.id}><td>{p.id}</td><td>Self-pickup</td><td>{p.date} {p.time}</td><td>{p.partnerId} {p.notes}</td><td className="small">{p.enteredAt}</td><td><button className="btn secondary" onClick={() => remove(p.id)}>Remove</button></td></tr>)}
          </tbody></table>}
      </Section>

      <div className="grid g2">
        <Section title="What transportation data exists">
          <table><thead><tr><th>Item</th><th>Status</th><th>Detail</th></tr></thead><tbody>
            {d.availability.map(a => <tr key={a.item}><td>{a.item}</td><td><span className={'badge ' + (a.status === 'Missing' ? 'st-excl' : a.status === 'Partial' ? 'st-cond' : 'st-ok')}>{a.status}</span></td><td className="small">{a.detail}</td></tr>)}
          </tbody></table>
        </Section>
        <Section title={`Scheduled trips in the export (${d.scheduledTrips.length})`} note="Portal orders with a requested delivery/pickup date in the window (p3_orders). Truck, stop order and spare space are not recorded.">
          <div className="table-wrap" style={{ maxHeight: 360 }}><table><thead><tr><th>Date</th><th>Type</th><th>Partner</th><th>ZIP / town</th><th>Order</th><th>Status</th></tr></thead><tbody>
            {d.scheduledTrips.map(t => <tr key={t.orderNo}><td>{t.date}</td><td>{t.type}</td><td>{t.partnerId}</td><td>{t.zip} {t.town}</td><td>{t.orderNo}</td><td>{t.status}</td></tr>)}
          </tbody></table></div>
        </Section>
      </div>
      <Section title="Historical partner store pickups (evidence only)" note="Partners that collected from grocery stores Nov 30–Dec 5 (p1_store_pickups_week). Shows they run pickups; not a scheduled trip.">
        <div className="row">{Object.entries(d.historicalStorePickups).sort((a, b) => b[1] - a[1]).map(([p, n]) => <span key={p} className="badge st-neutral">{p}: {n} pickups</span>)}</div>
      </Section>
    </div>
  )
}
