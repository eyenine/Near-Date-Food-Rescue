# Nourish AI

**Intelligent food-to-partner matching and transportation-aware allocation for near-date food**
*Right Food. Right Partner. Right Route. Right Time.*

Built for the Montgomery County Food Bank (MCFB) Houston Claude Code Impact Lab, problem 1 (near-date food).
React frontend + Spring Boot backend, working only from the static sample exports in the competition repo.

**Who it is for:** the Retail Sourcing Coordinator and the Operations and Inventory manager each morning, with the
Transportation Supervisor for the truck side. Warehouse leads (no Claude seat) get the printed action sheet.

## What it does

| Step | Page | What goes in | What comes out | What a person still decides |
|---|---|---|---|---|
| 1 | Overview | All exports | KPIs, charts, alerts, filters | Where to start |
| 2 | Urgent Inventory | `p1_inventory_on_hand.csv` | Ranked morning list with days left, evidence, flags, next action (CSV) | Food condition, label type |
| 3 | Smart Partner Matching | partners, calendar, orders | Top 5 partners per pallet, score breakdown, "why", exclusions | Which partner to offer |
| 4 | Transportation Planner | `p3_orders`, store pickups, staff inputs | Trip-by-trip plan (existing delivery / self-pickup / consolidated / dedicated / unknown); staff can enter truck runs and pickups | Routes, truck space |
| 5 | Joint Allocation Optimizer | all of the above | Coordinated pallet → partner → transport plan, proposed vs conditional, unmatched + escalation (CSV) | Approval |
| 6 | Impact Comparison | same | Transport-aware vs partner-only; shelf-life-aware vs oldest-first; scenario controls | Nothing: modelled only |
| 7 | Offer & Approval Center | a proposed line | Verification checklist, editable message, manual send/accept/decline recording, local reservations, alternatives, audit trail | Everything |
| 8 | Warehouse Report | approved offers + plan | Printable US Letter sheet (B/W) and CSV | Sign-off |
| 9 | Data Quality & Assistant | all | Data checks, assumptions, rule-based Q&A | – |

## Run it (Windows)

Prerequisites: **Java 17+** and **Node.js 18+** (Maven is downloaded automatically by the wrapper).

The backend reads the competition CSVs from `../../impact-labs-december-2026/data` relative to `backend/`
(this matches `hackathon\Problem 1\Project` next to `hackathon\Problem 1\impact-labs-december-2026`). If that folder
is missing it falls back to a read-only copy bundled in `backend/src/main/resources/sample-data/`. Another folder:
`set RESCUEROUTE_DATA_DIR=C:\path\to\data` before starting.

Note: the product is now called **Nourish AI**. Internal identifiers keep the original working name (Java package `org.mcfb.rescueroute`, Maven artifact `rescueroute-backend`, npm package `rescueroute-frontend`, `rescueroute.*` properties and `RESCUEROUTE_*` environment variables) so existing setups keep working.

Terminal 1 (backend, http://localhost:8080):
```
cd backend
mvnw.cmd spring-boot:run
```
Terminal 2 (frontend, http://localhost:5173):
```
cd frontend
npm install
npm run dev
```
Then open **http://localhost:5173**. Or double-click `start-backend.bat` and then `start-frontend.bat`.
(macOS/Linux: `./mvnw spring-boot:run` and the same npm commands.)

Tests: `cd backend` then `mvnw.cmd test` (18 business-rule tests).

## Hard rules the code enforces

- Never writes to Primarius or to the source CSVs. Local state lives only in `backend/state/` (offers, audit trail, staff transport inputs).
- `available_cases = max(0, cases_on_hand − cases_on_open_orders) − cases held by active local offers`. Open orders are never touched; no allocation exceeds it.
- Partner storage (cooler / freezer / cold pallets) and timing (non-cancelled distribution inside the window) are mandatory; scores never override them.
- Known partner capacity and staff-entered truck capacity are enforced across all pallets in a plan.
- Missing information gives a **Conditional** recommendation, never a confirmed one. Nothing is approved by the system.
- No food-safety calls: ≤0 days left means "staff review", unknown dates mean "unknown", and neither is auto-matched.
- Messages are drafts only; staff send them and record the outcome by hand.
- Historical store pickups are evidence, never a confirmed future trip. No distances, routes or costs are invented.
- Works offline; no AI API key needed. The assistant is rule-based and labelled as such.

## How the algorithms work

**Urgency.** Days left = label date − analysis date when a label is recorded (confidence high, label type still to check);
otherwise the export's `est_days_left` (category estimate, illustrative) shifted by days since the Dec 11 snapshot; otherwise unknown.
Tiers (configurable): ≤0 staff review, 1 critical, 2 high, 3–5 elevated, >5 routine. Sorted boxes keep their donation date and
get a new received date; the engine never uses received date for shelf life and flags the mismatch.

**Matching.** Window = analysis date → analysis date + min(rescue window, days left). Mandatory checks (above), then a score out of 100:
timing 35, transport readiness 30, capacity/demand 20, ZIP grouping 15. Factors without data are dropped and the rest re-normalised;
the breakdown is shown for every partner. The score is a decision-support heuristic, not a probability.

**Transportation classes** (strongest evidence first): staff-entered truck stopping at the partner → staff-confirmed pickup →
delivery/pickup already scheduled in `p3_orders` before the distribution → consolidation with a truck/delivery going to the same ZIP
(or town) → dedicated run (delivery partner) or unknown (dock-pickup partner with no trip).

**Joint allocation.** Decision x(pallet i, partner j, transport k) in whole cases. Urgency-first greedy: for each urgent pallet, re-score
all partners with the current used capacity, truck loads and trips already planned, assign to the best one up to its capacity, allow a
second partner (≥5 cases) to limit fragmentation. Dedicated trips planned earlier become consolidation anchors for later pallets.
Optional MILP was not implemented (see limitations).

## Verified findings from the sample data (analysis date Dec 11, 2026, default settings, SYNTHETIC switch off)

- 309 pallets, 95 partners, 437 calendar events (100 cancelled), 70 stores, 325 portal orders.
- 58 urgent pallets (≤5 days), 22 critical/high, ~39,653 lbs of urgent uncommitted stock (estimate). 15 pallets are at/past their date → staff review. 10 non-food pallets have no date at all.
- 152 of 309 pallets have no label date; 142 rely on a category estimate.
- 14 sorted produce boxes (M3000) have received dates 1–3 days newer than the donation date; 8 of them have ≤2 days left.
- **Oldest-first goes wrong:** the oldest donations (Aug 13–17) are frozen turkey, canned goods and beans with 10–544 days left. With a
  daily capacity of 15 pallets, donation-date-first and received-date-first place **0** urgent pallets; shelf-life-aware places 15 (~10,850 lbs, modelled).
  Bread PID487623 (1 day left) is #1 for Nourish and #235 by donation date.
- **Transport-aware vs partner-only** (same checks, unlimited capacity): dedicated trips 2 → 0, existing deliveries used 1 → 3, self-pickups 1 → 4,
  unknown-transport trips 8 → 5, lines with complete data 2 → 13, for ~0.6% fewer modelled urgent pounds (39,431 vs 39,653 lbs).
- 32 partners have a blank "can take same-day offer" field and 6 shelters are not in the calendar: matches with them are conditional.

All figures are modelled on invented sample data: potentially rescuable pounds, not measured waste, fuel or cost savings.

## SYNTHETIC demo data (switch in the sidebar, on by default)

The real exports have no truck routes, vehicle capacities, partner food preferences, coordinates or warehouse location. To make the demo
feel realistic, `synthetic-data/` holds **invented** values in their own files. They are never mixed into the real CSVs, never presented as
MCFB data, and every place they are used says **SYNTHETIC** (purple dashed banner, tags, evidence text). Untick
**Include SYNTHETIC demo data** to get results from the real exports only (identical to before; a test checks this).

| File | What it invents | How the engine uses it |
|---|---|---|
| `synthetic_truck_runs.csv` | 13 truck runs Dec 11–14 built around real scheduled deliveries in `p3_orders`, with vehicle, refrigeration, capacity, planned load and spare pallets | Same as a staff-entered run: spare pallets are a hard limit; partners on a run become EXISTING_DELIVERY |
| `synthetic_partner_preferences.csv` | One row per partner: categories it does not accept / prefers, a max same-day case limit | "Does not accept" excludes; "prefers" adds a note; the case limit is a hard cap across the plan |
| `synthetic_zip_locations.csv` | Approximate centroids for the 21 ZIPs and an assumed MCFB point | Straight-line km for consolidation (≤12 km to a stop already on a trip) and the schematic map. Never shown as a road distance |

Regenerate with `python tools/generate_synthetic.py <path-to>/impact-labs-december-2026/data synthetic-data` (fixed seed 20261211).
The backend reads `../synthetic-data` (override with `RESCUEROUTE_SYNTHETIC_DIR`) and falls back to a bundled copy.

With the switch on, the Transportation Planner draws a **schematic network map** (warehouse → partner ZIP lines coloured by transport class,
faint green loops for synthetic routes), and the Impact Comparison adds straight-line dedicated-trip km.

Transport-aware vs partner-only **with synthetic data on** (Dec 11, defaults): existing deliveries used 2 → 5, dedicated trips 1 → 0,
lines with complete data 7 → 11, modelled urgent lbs 35,788 → 37,909, synthetic straight-line dedicated km 34 → 0.
These are illustrations on invented routes, not evidence about MCFB operations.

## Assumptions

- Snapshot date is Dec 11, 2026 06:30 (data README). Analysis dates later than that shift category estimates and are flagged as stale.
- `cold_storage_pallets` covers fridge and freezer together; it is treated as free space although today's free space is not in the export.
- A partner's allocation counts as pallet-equivalents (cases ÷ cases on the pallet) against its storage capacity.
- `can_take_same_day_offer = no` excludes a partner from unplanned rescue loads; blank or "call first" makes the match conditional.
- Portal orders (problem-3 sample file) are the only evidence of trips already going to a partner.
- Daily shelter meal programs (not in the calendar) can be matched only conditionally.

## Limitations

- No addresses, coordinates, warehouse location, routes or vehicle data in the exports. With the SYNTHETIC switch off, no map, distance or cost is calculated (a transportation table replaces the map). With it on, the map and km use invented approximate locations and are labelled as such; cost and fuel are never estimated.
- Food-category preferences of partners are not in the data; they are evaluated only from the SYNTHETIC preference file when the switch is on.
- Greedy allocation, not a proven optimum; MILP comparison and a connected Claude assistant were not built in the time box.
- Single-user local state (JSON files); no authentication.
- Label type (best-by vs use-by) is not recorded, so every label is flagged for staff verification.

## Project layout

```
backend/   Spring Boot 3 (Java 17) — data/ (CSV loading), engine/ (urgency, matching, transport, allocation, comparison),
           offers/ (workflow + JSON state), transport/ (staff inputs), report/ (warehouse sheet), assistant/, api/
           src/test/… BusinessRulesTest (18 tests), SyntheticDataTest (4 tests)
frontend/  React 18 + Vite + Recharts — src/pages/* one file per page, src/ui.jsx shared components
synthetic-data/  SYNTHETIC demo files (invented, labelled) + README
tools/generate_synthetic.py  regenerates them from the real exports
DEMO.md    3–5 minute demo script
```

Owner suggestion: Retail Sourcing Coordinator (daily list and offers) with the Transportation Supervisor (trip plan).
