"""Generate SYNTHETIC demo data for Nourish AI (seeded, reproducible).

Everything written here is invented to make the demo more realistic where the MCFB sample exports have gaps
(vehicle capacity, truck routes, partner food preferences, locations). It is NOT MCFB data and the app labels it
as synthetic everywhere. The original exports are only read, never modified.

Usage:  python tools/generate_synthetic.py <path-to-competition-data-folder> <output-folder>
"""
import csv, random, sys, os, datetime as dt
from collections import defaultdict

data_dir, out = sys.argv[1], sys.argv[2]
os.makedirs(out, exist_ok=True)
rnd = random.Random(20261211)

def read(name):
    with open(os.path.join(data_dir, name), newline='', encoding='utf-8') as f:
        return list(csv.DictReader(f))

partners = {p['partner_id']: p for p in read('shared_partners.csv')}
orders = read('p3_orders.csv')

# 1. Approximate ZIP centroids (rounded public approximations) + an ASSUMED warehouse point. Not addresses.
ZIPS = {
    '77301': (30.316, -95.454), '77302': (30.239, -95.386), '77303': (30.380, -95.380), '77304': (30.330, -95.520),
    '77306': (30.278, -95.320), '77316': (30.360, -95.680), '77318': (30.440, -95.550), '77354': (30.210, -95.650),
    '77355': (30.150, -95.750), '77356': (30.430, -95.670), '77357': (30.160, -95.200), '77362': (30.160, -95.680),
    '77365': (30.110, -95.270), '77378': (30.450, -95.430), '77380': (30.140, -95.470), '77381': (30.170, -95.500),
    '77382': (30.210, -95.530), '77384': (30.230, -95.490), '77385': (30.190, -95.420), '77386': (30.120, -95.390),
    '77873': (30.570, -95.850),
}
with open(os.path.join(out, 'synthetic_zip_locations.csv'), 'w', newline='') as f:
    w = csv.writer(f)
    w.writerow(['zip', 'lat', 'lon', 'kind', 'note'])
    for z, (la, lo) in sorted(ZIPS.items()):
        w.writerow([z, la, lo, 'zip_centroid_approx', 'SYNTHETIC/approximate ZIP centroid for demo; not an address'])
    w.writerow(['MCFB', 30.300, -95.450, 'warehouse_assumed', 'SYNTHETIC assumed warehouse point (Conroe area) for demo; verify'])

# 2. Truck runs: wrap the REAL scheduled delivery orders (p3_orders) into synthetic routes with vehicle capacity.
by_day = defaultdict(list)
for o in orders:
    if o['delivery_or_pickup'] == 'Delivery' and o['requested_date'] >= '2026-12-11':
        by_day[o['requested_date']].append(o)
rows = []
for day in sorted(by_day):
    stops = sorted({o['partner_id'] for o in by_day[day]}, key=lambda p: (partners[p]['town'], partners[p]['zip']))
    # split into up to 3 routes by town order
    n = max(1, min(3, (len(stops) + 4) // 5))
    chunks = [stops[i::n] for i in range(n)]
    for i, ch in enumerate(chunks):
        if not ch: continue
        cap = rnd.choice([12, 14, 18, 22, 26])
        loaded = min(cap - 1, sum(rnd.choice([1, 1.5, 2, 2.5, 3]) for _ in ch))
        rows.append({'truck_run_id': f'SYN-{day[5:7]}{day[8:]}-{"ABC"[i]}', 'date': day,
                     'departure_time': ['07:00', '08:30', '10:00'][i], 'vehicle': ['Box truck 26ft', 'Reefer 24ft', 'Reefer 26ft'][i],
                     'refrigerated': 'no' if i == 0 and rnd.random() < 0.6 else 'yes', 'capacity_pallets': cap,
                     'planned_load_pallets': round(loaded, 1), 'spare_pallets': round(cap - loaded, 1),
                     'stops': ' '.join(ch), 'note': 'SYNTHETIC route built around real p3_orders deliveries; capacity/load invented'})
with open(os.path.join(out, 'synthetic_truck_runs.csv'), 'w', newline='') as f:
    w = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
    w.writeheader(); w.writerows(rows)

# 3. Partner food preferences / restrictions by type (invented but plausible).
CATS = ['Produce', 'Bakery', 'Dairy', 'Deli / prepared', 'Meat / protein', 'Frozen prepared', 'Dry grocery', 'Beverages', 'Non-food / mixed goods', 'Unsorted']
prefs = []
for pid, p in partners.items():
    t = p['type']
    no = set()
    if t == 'School pantry': no |= {'Meat / protein', 'Deli / prepared', 'Unsorted'}
    if t == 'Senior housing site': no |= {'Unsorted', 'Beverages'}
    if t == 'Meal site' or t.startswith('Shelter'): no |= {'Non-food / mixed goods'}
    if t == 'Mobile market host': no |= {'Unsorted'}
    if rnd.random() < 0.15: no.add(rnd.choice(['Bakery', 'Produce', 'Dairy']))
    max_same_day = rnd.choice([10, 20, 30, 40, 60, 80])
    prefs.append({'partner_id': pid, 'does_not_accept': ';'.join(sorted(no)), 'prefers': ';'.join(sorted(rnd.sample([c for c in CATS[:7] if c not in no], 2))),
                  'max_same_day_cases': max_same_day, 'note': 'SYNTHETIC preferences for demo; confirm with the partner'})
with open(os.path.join(out, 'synthetic_partner_preferences.csv'), 'w', newline='') as f:
    w = csv.DictWriter(f, fieldnames=list(prefs[0].keys()))
    w.writeheader(); w.writerows(prefs)
print(f'wrote {len(rows)} truck runs, {len(prefs)} partner preference rows, {len(ZIPS)} ZIP points to {out}')
