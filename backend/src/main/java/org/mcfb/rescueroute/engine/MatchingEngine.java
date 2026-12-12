package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.model.*;
import org.mcfb.rescueroute.transport.TransportClass;
import org.mcfb.rescueroute.transport.TruckRun;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Partner matching: mandatory eligibility checks first (never overridden by scoring), then a weighted score.
 * Mandatory: usable pallet date, uncommitted stock, distribution inside the operational window, storage
 * (cooler for refrigerated, freezer for frozen, cold pallets > 0), partner willing to take unplanned loads,
 * remaining known partner capacity and remaining known truck capacity.
 * Not in the data, so not evaluated: food-category preferences, addresses / road distance, live free storage.
 */
public final class MatchingEngine {

    private MatchingEngine() {}

    /** Prebuilt lookups so allocation does not regroup for every pallet. */
    public record Index(Map<String, List<DistributionEvent>> events, Map<String, List<ScheduledOrder>> orders,
                        List<ScheduledOrder> allOrders, Map<String, Partner> partners, Map<String, Integer> hist) {
        public static Index of(DataSet ds) {
            return new Index(ds.events().stream().collect(Collectors.groupingBy(DistributionEvent::partnerId)),
                    ds.orders().stream().collect(Collectors.groupingBy(ScheduledOrder::partnerId)), ds.orders(),
                    ds.partnersById(), ds.historicalStorePickupsByPartner());
        }
    }

    public static LocalDate windowEnd(PalletAnalysis a, MatchContext ctx) {
        if (a.daysLeft() == null || a.daysLeft() <= 0) return null;
        return ctx.analysisDate.plusDays(Math.min(ctx.rescueWindowDays, a.daysLeft()));
    }

    public static String storageClass(String storage) { return "Dry".equalsIgnoreCase(storage) ? "DRY" : "COLD"; }

    public static List<PartnerMatch> evaluate(PalletAnalysis a, DataSet ds, MatchContext ctx) {
        return evaluate(a, ds, ctx, Index.of(ds));
    }

    /** All partners evaluated for a pallet: usable ones first by score, then excluded ones. */
    public static List<PartnerMatch> evaluate(PalletAnalysis a, DataSet ds, MatchContext ctx, Index ix) {
        List<PartnerMatch> out = new ArrayList<>();
        for (Partner p : ds.partners()) out.add(evaluateOne(a, p, ix, ctx));
        out.sort(Comparator.comparing((PartnerMatch m) -> m.usable() ? 0 : 1)
                .thenComparing(m -> -m.score())
                .thenComparing(m -> m.daysUntilDistribution() == null ? 99 : m.daysUntilDistribution())
                .thenComparing(PartnerMatch::partnerId));
        return out;
    }

    public static PartnerMatch evaluateOne(PalletAnalysis a, Partner p, Index ix, MatchContext ctx) {
        List<String> excl = new ArrayList<>(), missing = new ArrayList<>(), cond = new ArrayList<>();
        Pallet pal = a.pallet();
        LocalDate start = ctx.analysisDate;
        LocalDate end = windowEnd(a, ctx);
        List<DistributionEvent> events = ix.events().getOrDefault(p.partnerId(), List.of());

        if (ctx.excludedPartners.contains(p.partnerId())) excl.add("Excluded by staff for this pallet (e.g. declined an offer)");
        if (a.tier() == Tier.STAFF_REVIEW) excl.add("Pallet needs staff review (at or past its date): no automatic matching");
        if (a.tier() == Tier.UNKNOWN) excl.add("Pallet has no usable date: no automatic matching until staff confirm one");
        if (a.availableCases() <= 0) excl.add("No uncommitted cases available");

        // ---- distribution timing (mandatory) ----
        DistributionEvent next = null;
        LocalDate nextDate = null;
        String distType = null, startTime = null;
        Integer households = null;
        if (end != null) {
            List<DistributionEvent> inWindow = events.stream().filter(e -> !e.date().isBefore(start) && !e.date().isAfter(end))
                    .sorted(Comparator.comparing(DistributionEvent::date)).toList();
            next = inWindow.stream().filter(e -> !e.cancelled()).findFirst().orElse(null);
            if (next != null) {
                nextDate = next.date(); distType = next.distributionType(); startTime = next.startTime(); households = next.expectedHouseholds();
            } else if (p.isDailyProgram() && events.isEmpty()) {
                nextDate = start; distType = "Daily in-house meals (partner list)";
                cond.add("Daily meal program per partner list, not in the calendar: confirm they can use this item");
            } else {
                String cancelled = inWindow.stream().filter(DistributionEvent::cancelled)
                        .map(e -> e.date() + " cancelled (" + (e.cancelReason().isBlank() ? "no reason" : e.cancelReason()) + ")")
                        .collect(Collectors.joining("; "));
                LocalDate later = events.stream().filter(e -> !e.cancelled() && e.date().isAfter(end)).map(DistributionEvent::date).min(Comparator.naturalOrder()).orElse(null);
                excl.add("No distribution between " + start + " and " + end + (cancelled.isEmpty() ? "" : " [" + cancelled + "]")
                        + (later == null ? "" : "; next is " + later + ", after the operational window"));
            }
            if (nextDate != null && a.lastUsefulDate() != null && nextDate.equals(a.lastUsefulDate()))
                cond.add("Distribution falls on the last estimated day: verify condition before release");
        }
        Integer daysUntil = nextDate == null ? null : (int) ChronoUnit.DAYS.between(start, nextDate);

        // ---- storage (mandatory) ----
        String cls = storageClass(pal.storage());
        boolean cold = cls.equals("COLD");
        String storageEv;
        Double cap;
        if ("Refrigerated".equalsIgnoreCase(pal.storage())) {
            cap = p.coldStoragePallets();
            if (p.hasCooler() == null) { missing.add("has_cooler"); excl.add("Cooler status unknown for refrigerated food"); }
            else if (!p.hasCooler()) excl.add("No cooler on record (refrigerated food)");
            storageEv = "Cooler " + yn(p.hasCooler()) + ", ~" + fmt(cap) + " cold pallets";
        } else if ("Frozen".equalsIgnoreCase(pal.storage())) {
            cap = p.coldStoragePallets();
            if (p.hasFreezer() == null) { missing.add("has_freezer"); excl.add("Freezer status unknown for frozen food"); }
            else if (!p.hasFreezer()) excl.add("No freezer on record (frozen food)");
            storageEv = "Freezer " + yn(p.hasFreezer()) + ", ~" + fmt(cap) + " cold pallets (fridge+freezer figure)";
        } else {
            cap = p.dryStoragePallets();
            storageEv = "Dry storage ~" + fmt(cap) + " pallets";
        }
        Double remaining = null;
        if (cap == null) { missing.add(cold ? "cold_storage_pallets" : "dry_storage_pallets"); cond.add("Storage capacity unknown"); }
        else if (cap <= 0) {
            if (cold) excl.add("Reports 0 pallets of cold storage");
            else cond.add("No dry storage reported: only works if handed out the day it arrives");
        }
        if (cap != null && cap > 0) {
            remaining = Math.max(0, cap - ctx.usedPallets.getOrDefault(p.partnerId() + "|" + cls, 0.0));
            if (remaining <= 1e-9) excl.add("Known " + cls.toLowerCase() + " capacity (" + fmt(cap) + " pallets) already used by this plan");
        }

        // ---- SYNTHETIC partner preferences (only with the demo switch on) ----
        Integer caseCap = null;
        String prefNote = null;
        if (ctx.syn != null) {
            var pref = ctx.syn.preferences().get(p.partnerId());
            if (pref != null) {
                if (pref.doesNotAccept().contains(pal.category())) excl.add("SYNTHETIC preference: does not accept " + pal.category());
                if (pref.prefers().contains(pal.category())) prefNote = "SYNTHETIC preference: prefers " + pal.category();
                if (pref.maxSameDayCases() != null) {
                    caseCap = Math.max(0, pref.maxSameDayCases() - ctx.usedCases.getOrDefault(p.partnerId(), 0));
                    if (caseCap == 0) excl.add("SYNTHETIC limit of " + pref.maxSameDayCases() + " same-day cases already used by this plan");
                }
            }
        }

        // ---- willingness (mandatory when 'no') ----
        String sameDay = p.canTakeSameDayOffer() == null ? "" : p.canTakeSameDayOffer().trim().toLowerCase();
        double willing;
        switch (sameDay) {
            case "yes" -> willing = 1.0;
            case "no" -> { willing = 0; excl.add("Partner list says it cannot take unplanned loads"); }
            case "call first" -> { willing = 0.8; cond.add("Partner list says 'call first' for unplanned loads"); }
            default -> { willing = 0.6; missing.add("can_take_same_day_offer"); cond.add("Unknown whether partner can take an unplanned load"); }
        }

        // ---- transportation ----
        TransportEngine.Option t = null;
        List<String> transportVerify = new ArrayList<>();
        Double truckRem = null;
        if (nextDate != null) {
            t = TransportEngine.classify(p, start, nextDate, cold, ctx, ix.orders().getOrDefault(p.partnerId(), List.of()),
                    ix.allOrders(), ix.partners(), ix.hist().get(p.partnerId()));
            cond.addAll(t.conditions());
            transportVerify.addAll(t.verify());
            if (t.truckId() != null) {
                final String tid = t.truckId();
                TruckRun tr = ctx.transport.trucks.stream().filter(x -> x.id.equals(tid)).findFirst().orElse(null);
                if (tr != null && tr.spareCapacityPallets != null)
                    truckRem = Math.max(0, tr.spareCapacityPallets - ctx.usedTruck.getOrDefault(tr.id, 0.0));
            }
            if (t.cls() == TransportClass.UNKNOWN) missing.add("confirmed transportation");
        }

        String capacityEv = (cap == null ? "Capacity unknown" : "~" + fmt(cap) + " " + cls.toLowerCase() + " pallets"
                + (remaining != null && remaining < cap ? " (" + fmt(round(remaining)) + " left in this plan)" : ""))
                + "; families/week " + (p.familiesPerWeek() == null ? "unknown" : p.familiesPerWeek())
                + (households == null ? "" : "; " + households + " households expected") + ". Free space today is not in the export."
                + (caseCap == null ? "" : " SYNTHETIC same-day limit: " + caseCap + " more case(s).");

        // ---- score ----
        Map<String, Double> factors = new LinkedHashMap<>(), w = new LinkedHashMap<>();
        if (daysUntil != null) {
            int span = Math.max(1, (int) ChronoUnit.DAYS.between(start, end) + 1);
            double tf = 1.0 - (double) daysUntil / span;
            if (next == null) tf = Math.min(tf, 0.8);
            factors.put("timing", tf); w.put("timing", ctx.weights.timing());
        }
        if (t != null) {
            double r = t.cls().readiness;
            if (t.cls() == TransportClass.UNKNOWN && ix.hist().getOrDefault(p.partnerId(), 0) > 0) r += 0.1;
            factors.put("transport", r * willing); w.put("transport", ctx.weights.transport());
        }
        if (cap != null) {
            int hh = households != null ? households : (p.familiesPerWeek() == null ? 0 : p.familiesPerWeek());
            factors.put("capacity", 0.5 * Math.min(1.0, (remaining == null ? cap : remaining) / 4.0) + 0.5 * Math.min(1.0, hh / 150.0));
            w.put("capacity", ctx.weights.capacity());
        }
        if (t != null && t.proximity() != null) { factors.put("proximity", t.proximity()); w.put("proximity", ctx.weights.proximity()); }
        else missing.add("geography (no trips in window to group with; no addresses or coordinates in the exports)");
        factors.keySet().removeIf(k -> w.get(k) <= 0);
        w.keySet().removeIf(k -> !factors.containsKey(k));
        double wsum = w.values().stream().mapToDouble(Double::doubleValue).sum();
        Map<String, Double> breakdown = new LinkedHashMap<>(), wNorm = new LinkedHashMap<>();
        double score = 0;
        for (String k : factors.keySet()) {
            double wn = wsum <= 0 ? 0 : w.get(k) / wsum;
            wNorm.put(k, round(wn * 100));
            double pts = factors.get(k) * wn * 100;
            breakdown.put(k, round(pts));
            score += pts;
        }

        // ---- quantity ----
        int recCases = 0;
        if (excl.isEmpty() && pal.casesOnHand() != null && pal.casesOnHand() > 0) {
            int byCap = remaining == null ? a.availableCases() : (int) Math.floor(remaining * pal.casesOnHand() + 1e-9);
            int byTruck = truckRem == null ? Integer.MAX_VALUE : (int) Math.floor(truckRem * pal.casesOnHand() + 1e-9);
            int byPref = caseCap == null ? Integer.MAX_VALUE : caseCap;
            recCases = Math.max(0, Math.min(a.availableCases(), Math.min(byCap, Math.min(byTruck, byPref))));
            if (recCases == 0) excl.add("Remaining partner or truck capacity is less than one case");
        }
        Double recLbs = recCases > 0 && pal.lbs() != null ? pal.lbs() * recCases / pal.casesOnHand() : null;

        boolean hardMissing = missing.stream().anyMatch(m -> !m.startsWith("geography"));
        String status = !excl.isEmpty() ? "EXCLUDED" : (cond.isEmpty() && !hardMissing ? "ELIGIBLE" : "CONDITIONAL");
        if (!excl.isEmpty()) score = 0;
        List<String> verify = new ArrayList<>(a.verification());
        verify.add("Confirm partner can receive and store the quantity");
        verify.addAll(transportVerify);
        if (cold) verify.add("Confirm cold chain (" + pal.storage().toLowerCase() + ") from dock to partner");
        String expl = excl.isEmpty()
                ? p.label() + " (" + p.partnerId() + ", " + p.type() + ", " + p.town() + ") distributes "
                  + (daysUntil == 0 ? "today" : "in " + daysUntil + " day(s)") + " (" + nextDate + "). " + storageEv + ". "
                  + (t == null ? "" : t.cls().label + ": " + t.evidence()) + (prefNote == null ? "" : " " + prefNote + ".")
                  + " Suggested " + recCases + " case(s)."
                : "Not eligible: " + String.join("; ", excl) + ".";
        return new PartnerMatch(p.partnerId(), p.label(), p.type(), p.town(), p.zip(), status, nextDate, distType, startTime, households,
                daysUntil, storageEv, capacityEv,
                t == null ? null : t.cls().name(), t == null ? null : t.cls().label, t == null ? null : t.source(), t == null ? null : t.evidence(),
                t == null ? null : t.tripDate(), t == null ? null : t.truckId(), t == null ? null : t.geoEvidence(),
                cap, remaining, recCases, recLbs, round(score), breakdown, wNorm, expl, missing, cond, excl, verify);
    }

    private static String yn(Boolean b) { return b == null ? "unknown" : b ? "yes" : "no"; }
    private static String fmt(Double d) { return d == null ? "?" : (d == Math.floor(d) ? String.valueOf(d.intValue()) : String.valueOf(d)); }
    static double round(double d) { return Math.round(d * 10) / 10.0; }
}
