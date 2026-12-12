import React, { useState } from 'react'
import { Section } from '../ui.jsx'
import { qs } from '../api.js'

export default function WarehouseReport({ settings }) {
  const [key, setKey] = useState(0)
  const url = '/api/reports/warehouse.html' + qs(settings)
  return (
    <div>
      <div className="alert info">One sheet for warehouse leads and transportation staff, who do not have Claude seats. Black-and-white friendly, US Letter landscape. Section A lists only staff-approved offers; B and C are unapproved recommendations; D is the hold-for-review list.</div>
      <div className="row" style={{ marginBottom: 12 }}>
        <a className="btn" href={url} target="_blank" rel="noreferrer">Open printable sheet</a>
        <a className="btn" href={'/api/reports/warehouse.csv' + qs(settings)}>Download CSV</a>
        <a className="btn" href={'/api/reports/priority.csv' + qs(settings)}>Morning priority CSV</a>
        <a className="btn" href={'/api/reports/plan.csv' + qs(settings)}>Allocation plan CSV</a>
        <button className="btn secondary" onClick={() => setKey(k => k + 1)}>Refresh preview</button>
      </div>
      <Section title="Preview"><iframe key={key} className="report" src={url} title="Warehouse action sheet" /></Section>
    </div>
  )
}
