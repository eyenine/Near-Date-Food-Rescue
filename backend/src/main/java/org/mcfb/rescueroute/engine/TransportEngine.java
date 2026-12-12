package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.model.Partner;
import org.mcfb.rescueroute.model.ScheduledOrder;
import org.mcfb.rescueroute.transport.*;

import java.time.LocalDate;
import java.util.*;

/**
 * Classifies how food could reach a partner between the analysis date and its distribution date.
 * Evidence, strongest first:
 *  1. Staff-entered truck run stopping at the partner (vehicle capacity enforced when entered).
 *  2. Staff-entered self-pickup confirmation.
 *  3. A delivery / pickup already scheduled in the portal order export (p3_orders requested_date): existing trip,
 *     truck space and cold chain unconfirmed.
 *  4. Consolidation: a staff truck or scheduled delivery (or a trip this plan already needs) going to the same ZIP,
 *     else same town. ZIP grouping is not a distance; no road routing data exists in the exports.
 *  5. Otherwise DEDICATED (partner normally gets delivery) or UNKNOWN (partner normally picks up, no trip known).
 * Historical store pickups (p1_store_pickups_week) are shown as evidence only, never as a confirmed trip.
 */
public final class TransportEngine {
    private TransportEngine() {}

    public record Option(TransportClass cls, String source, String evidence, LocalDate tripDate, String truckId,
                         Double truckRemainingPallets, List<String> conditions, Double proximity, String geoEvidence, List<String> verify) {}

    public static Option classify(Partner p, LocalDate start, LocalDate byDate, boolean cold, MatchContext ctx,
                                  List<ScheduledOrder> ownOrders, List<ScheduledOrder> allOrdersInWindow,
                                  Map<String, Partner> partners, Integer historicalPickups) {
        List<String> cond = new ArrayList<>();
        List<String> ver = new ArrayList<>();
        String hist = historicalPickups != null && historicalPickups > 0
                ? " Historical evidence: collected from grocery stores " + historicalPickups + " time(s) Nov 30-Dec 5 (not a confirmed future trip)." : "";
        GeoResult geo = geography(p, start, byDate, ctx, allOrdersInWindow, partners);

        // 1. staff truck with this partner as a stop
        for (TruckRun t : ctx.transport.trucks) {
            LocalDate d = parse(t.date);
            if (d == null || d.isBefore(start) || d.isAfter(byDate) || !t.stopPartnerIds.contains(p.partnerId())) continue;
            if (cold && Boolean.FALSE.equals(t.refrigerated)) continue;
            Double rem = t.spareCapacityPallets == null ? null : t.spareCapacityPallets - ctx.usedTruck.getOrDefault(t.id, 0.0);
            if (rem != null && rem <= 1e-9) continue;
            if (t.spareCapacityPallets == null) cond.add("Truck " + t.id + " spare space not entered: confirm room");
            if (cold && t.refrigerated == null) ver.add("Confirm truck " + t.id + " can keep this item cold");
            return new Option(TransportClass.EXISTING_DELIVERY, t.synthetic ? "SYNTHETIC demo route" : "staff-confirmed",
                    (t.synthetic ? "SYNTHETIC route " : "Staff-entered truck ") + t.id + " stops here on " + d
                    + (t.departureTime == null || t.departureTime.isBlank() ? "" : " (departs " + t.departureTime + ")")
                    + (rem == null ? "" : String.format(", ~%.1f spare pallets left", rem)) + "." + hist, d, t.id, rem, cond, 1.0, "Direct stop on a confirmed run", ver);
        }
        // 2. staff-confirmed self pickup
        for (PickupConfirmation pc : ctx.transport.pickups) {
            LocalDate d = parse(pc.date);
            if (d == null || d.isBefore(start) || d.isAfter(byDate) || !p.partnerId().equals(pc.partnerId)) continue;
            if (cold) ver.add("Confirm partner vehicle can keep this item cold");
            return new Option(TransportClass.SELF_PICKUP, "staff-confirmed", "Staff confirmed partner pickup at the MCFB dock on " + d
                    + (pc.time == null || pc.time.isBlank() ? "" : " at " + pc.time) + "." + hist, d, null, null, cond, geo.proximity, geo.text, ver);
        }
        // 3. trip already scheduled in the order export
        Optional<ScheduledOrder> del = ownOrders.stream().filter(o -> o.isDelivery() && inRange(o.requestedDate(), start, byDate))
                .min(Comparator.comparing(ScheduledOrder::requestedDate));
        if (del.isPresent()) {
            ver.add("Scheduled delivery " + del.get().orderNo() + ": confirm truck space" + (cold ? " and cold chain" : ""));
            if ("Entered".equalsIgnoreCase(del.get().status())) cond.add("Order " + del.get().orderNo() + " is only 'Entered' on the portal");
            return new Option(TransportClass.EXISTING_DELIVERY, "export: p3_orders", "MCFB delivery already scheduled " + del.get().requestedDate()
                    + " (order " + del.get().orderNo() + ", " + del.get().status() + "): add to that load." + hist,
                    del.get().requestedDate(), null, null, cond, 1.0, "Direct: partner already on a scheduled delivery", ver);
        }
        Optional<ScheduledOrder> pu = ownOrders.stream().filter(o -> !o.isDelivery() && inRange(o.requestedDate(), start, byDate))
                .min(Comparator.comparing(ScheduledOrder::requestedDate));
        if (pu.isPresent()) {
            ver.add("Partner already collecting order " + pu.get().orderNo() + ": confirm vehicle room" + (cold ? " and cold chain" : ""));
            return new Option(TransportClass.SELF_PICKUP, "export: p3_orders", "Partner already picking up at the dock " + pu.get().requestedDate()
                    + " (order " + pu.get().orderNo() + ", " + pu.get().status() + ")." + hist, pu.get().requestedDate(), null, null, cond, geo.proximity, geo.text, ver);
        }
        // 4. consolidation by ZIP / town
        if (p.isDelivery() && geo.anchor != null) {
            cond.add("Add a stop to " + geo.anchor + ": Transportation to confirm route and space");
            return new Option(TransportClass.CONSOLIDATED, geo.anchorSource, "Could join " + geo.anchor + " (" + geo.text + "). Location grouping only, not a road route." + hist,
                    geo.anchorDate, geo.anchorTruck, null, cond, geo.proximity, geo.text, ver);
        }
        // 5. no trip known
        if (p.isDelivery()) {
            cond.add("No truck going there: a dedicated run would be needed");
            return new Option(TransportClass.DEDICATED, "partner list (gets_food_by)", "Normally receives MCFB delivery; no scheduled or confirmed run before the distribution." + hist,
                    byDate, null, null, cond, geo.proximity, geo.text, ver);
        }
        cond.add("Partner normally picks up at the dock but no pickup is scheduled: call to arrange");
        return new Option(TransportClass.UNKNOWN, "partner list (gets_food_by)", "Normally picks up at the MCFB dock; no pickup scheduled before the distribution." + hist,
                null, null, null, cond, geo.proximity, geo.text, ver);
    }

    private record GeoResult(Double proximity, String text, String anchor, String anchorSource, LocalDate anchorDate, String anchorTruck) {}

    /**
     * Geography against trips in the window. With SYNTHETIC approximate ZIP centroids: straight-line km to the nearest
     * anchor stop (<= 12 km can consolidate; proximity = 1 - km/30). Without them: same ZIP = 1, same town = 0.6.
     * proximity null = nothing to compare with (factor omitted). Never a road distance.
     */
    private static GeoResult geography(Partner p, LocalDate start, LocalDate byDate, MatchContext ctx,
                                       List<ScheduledOrder> allOrders, Map<String, Partner> partners) {
        record Anchor(String zip, String town, String label, String source, LocalDate date, String truck, int pri) {}
        List<Anchor> anchors = new ArrayList<>();
        for (TruckRun t : ctx.transport.trucks) {
            LocalDate d = parse(t.date);
            if (d == null || d.isBefore(start) || d.isAfter(byDate)) continue;
            Double rem = t.spareCapacityPallets == null ? null : t.spareCapacityPallets - ctx.usedTruck.getOrDefault(t.id, 0.0);
            if (rem != null && rem <= 1e-9) continue;
            for (String sid : t.stopPartnerIds) {
                Partner s = partners.get(sid);
                if (s == null || s.partnerId().equals(p.partnerId())) continue;
                anchors.add(new Anchor(s.zip(), s.town(), (t.synthetic ? "SYNTHETIC route " : "staff truck ") + t.id + " (stop " + sid + ") on " + d,
                        t.synthetic ? "SYNTHETIC demo route" : "staff-confirmed", d, t.id, 0));
            }
        }
        if (ctx.transportAware) for (Map.Entry<String, String> e : ctx.plannedTrips.entrySet()) {
            String[] k = e.getKey().split("\\|");
            LocalDate d = LocalDate.parse(k[1]);
            if (d.isBefore(start) || d.isAfter(byDate) || k[0].equals(p.partnerId())) continue;
            Partner s = partners.get(k[0]);
            anchors.add(new Anchor(e.getValue(), s == null ? null : s.town(), "this plan's run to " + k[0] + " on " + d, "this plan", d, null, 1));
        }
        for (ScheduledOrder o : allOrders) {
            if (!o.isDelivery() || !inRange(o.requestedDate(), start, byDate) || o.partnerId().equals(p.partnerId())) continue;
            Partner s = partners.get(o.partnerId());
            if (s == null) continue;
            anchors.add(new Anchor(s.zip(), s.town(), "scheduled delivery " + o.orderNo() + " to " + o.partnerId() + " on " + o.requestedDate(),
                    "export: p3_orders", o.requestedDate(), null, 2));
        }
        if (anchors.isEmpty()) return new GeoResult(null, "no trips in the window to compare with", null, null, null, null);
        Anchor best = null;
        double bestScore = -1;
        String bestText = null;
        for (Anchor a : anchors) {
            double sc;
            String txt;
            Double km = ctx.syn == null ? null : ctx.syn.km(p.zip(), a.zip());
            if (km != null) {
                if (km > 12) continue;
                sc = Math.max(0, 1 - km / 30.0);
                txt = km < 0.5
                        ? "same ZIP " + p.zip() + " (SYNTHETIC approximate centroid)"
                        : String.format("~%.1f km straight-line from ZIP %s to ZIP %s (SYNTHETIC approximate centroids, not a road distance)", km, p.zip(), a.zip());
            } else if (Objects.equals(a.zip(), p.zip())) { sc = 1.0; txt = "same ZIP " + p.zip(); }
            else if (Objects.equals(a.town(), p.town())) { sc = 0.6; txt = "same town (" + p.town() + ")"; }
            else continue;
            sc -= a.pri() * 0.001; // prefer staff/synthetic trucks with known capacity, then plan trips, then orders
            if (sc > bestScore) { bestScore = sc; best = a; bestText = txt; }
        }
        if (best == null) return new GeoResult(0.0, "no trip to a nearby ZIP in the window", null, null, null, null);
        return new GeoResult(Math.max(0, Math.round(bestScore * 1000) / 1000.0), bestText, best.label(), best.source(), best.date(), best.truck());
    }

    static boolean inRange(LocalDate d, LocalDate s, LocalDate e) { return d != null && !d.isBefore(s) && !d.isAfter(e); }

    static LocalDate parse(String s) {
        try { return s == null ? null : LocalDate.parse(s); } catch (Exception e) { return null; }
    }
}
