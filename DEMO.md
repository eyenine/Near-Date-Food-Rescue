# Nourish AI: 3–5 minute demo

Setup: backend and frontend running (see README), analysis date **2026-12-11**, rescue window **2**, Offer Center → **Reset demo**,
Transportation Planner → **Clear all**. All partner responses below are **simulated for the demo** and recorded by hand.

0. **Before you start:** untick **Include SYNTHETIC demo data** in the sidebar. Steps 1–9 use the real exports only, so the numbers below match.
1. **Overview (30 s).** Point at the snapshot banner: static Primarius export from 6:30 AM Dec 11, nothing live, nothing written back.
   KPIs: 309 pallets, 58 urgent (≤5 days), ~39,700 lbs urgent uncommitted (estimate), 15 for staff review. Read the red alert: 8 critical pallets to place today.
2. **Urgent Inventory (30 s).** Top row: PID487481 milk and PID487623 bread, 1 day left. Click a row: the "why" sentence, the evidence
   ("category estimate, verify"), and that 10 of 50 bread cases are already on open orders, so 40 are free.
   Filter **Sorted items → Sorted only**: mixed produce boxes received Dec 8–11 but donated Dec 5–9, several with ≤1 day left. Sorting reset the date, not the shelf life.
3. **Impact Comparison, part 2 (30 s).** Set daily processing capacity to **15**. Oldest donation date first reaches **0** urgent pallets
   (it spends the morning on August turkey and canned goods with months left); shelf-life-aware reaches 15. Bread is #1 for us, #235 by donation date. Modelled, not measured.
4. **Smart Partner Matching (45 s).** Pick PID487481 (milk). Top partner P-071: distributes today, has a cooler, and an **MCFB delivery is already
   scheduled** (order SO900347) so the milk can ride along. Show the score bar and that it is "conditional" because the partner list says "call first".
   Expand **Why other partners were excluded**: 20 no cold storage, 42 no distribution in the window, 4 cannot take unplanned loads.
5. **Joint Allocation Optimizer (30 s).** One coordinated plan: every case within available stock, partner cold/dry capacity respected across pallets.
   Proposed (data complete) vs Conditional (verify) tables; click a line for its rationale. Download the plan CSV.
6. **Transportation Planner (30 s).** The plan as trips: green existing deliveries, purple self-pickups, amber consolidated stops (same ZIP as a scheduled delivery), gray unknown.
   No map on purpose: the exports have no addresses or routes. Add a staff truck run (e.g. today, stops `P-072`, 0.5 spare pallets): the plan re-routes and the 0.5-pallet limit is enforced.
7. **Offer & Approval Center (60 s).** From Matching, **Create offer** for milk → P-071. Tick the four staff checks (approval is blocked until then), **Approve**,
   **Prepare draft**, edit the message, **Copy message** (we never send), **Record: sent manually**, then **Record: declined (demo)**:
   the 28 cases return to the pool, P-071 is excluded, and alternatives appear (P-040 already picking up at the dock today). Create the alternative offer and approve it. Show the audit trail.
8. **Warehouse Report (20 s).** Printable B/W US Letter sheet: section A approved pulls (the milk to P-040), B/C unapproved recommendations marked "do not move", D hold-for-review. CSV for the same.
9. **Impact Comparison, part 1 (20 s).** Reset capacity to 0. Transport-aware vs partner-only under identical checks: dedicated trips 2 → 0,
   existing deliveries 1 → 3, self-pickups 1 → 4, for ~0.6% fewer modelled pounds. Honest trade-off, no fuel or cost claims.
9b. **Turn the SYNTHETIC switch on (40 s).** Purple banner: invented truck routes, capacities, food preferences and ZIP locations, never MCFB data.
   Transportation Planner now shows the schematic network map and the synthetic truck runs (spare pallets enforced). Impact Comparison:
   existing deliveries 2 → 5, dedicated trips 1 → 0, straight-line dedicated km 34 → 0, all clearly labelled as illustrations.
10. **Close (15 s).** Who owns it: Retail Sourcing Coordinator with the Transportation Supervisor. Monday-usable outputs: CSVs, message drafts, printed sheet. Staff decide everything.

Strongest verified findings: see README "Verified findings".
