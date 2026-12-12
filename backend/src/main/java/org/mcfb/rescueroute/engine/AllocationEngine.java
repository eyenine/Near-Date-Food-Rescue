package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.model.*;
import org.mcfb.rescueroute.transport.TransportClass;
import org.mcfb.rescueroute.transport.SyntheticData;
import org.mcfb.rescueroute.transport.TransportInputs;
import org.mcfb.rescueroute.transport.TruckRun;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Deterministic, urgency-first, transport-aware greedy allocation, coordinated across pallets.
 * Hard constraints: per-pallet total <= available uncommitted cases (after local reservations); existing orders
 * untouched; known partner capacity and known (staff-entered) truck capacity respected across allocations;
 * storage/cold chain and timing eligibility from MatchingEngine; whole non-negative cases; missing data ->
 * CONDITIONAL, never confirmed. Every strategy uses the same candidate pool, eligibility, capacities, window and
 * daily processing capacity; strategies differ only in processing order and ranking weights.
 */
public final class AllocationEngine {

    public enum Ordering { URGENCY, DONATION_DATE, RECEIVED_DATE }

    public enum Strategy {
        JOINT("Proposed B: joint partner matching + transportation-aware allocation", Ordering.URGENCY, true),
        PARTNER_ONLY("Baseline A: partner-only matching (storage, timing, capacity, urgency; ignores transportation)", Ordering.URGENCY, false),
        DONATION_DATE_FIRST("Oldest original donation date first (date-problem baseline)", Ordering.DONATION_DATE, true),
        RECEIVED_DATE_FIRST("Oldest received date first (FIFO as the warehouse system sees it; sorting resets this date)", Ordering.RECEIVED_DATE, true);
        public final String description;
        public final Ordering ordering;
        public final boolean transportAware;
        Strategy(String d, Ordering o, boolean t) { description = d; ordering = o; transportAware = t; }
    }

    public record Params(Strategy strategy, int maxPalletsPerDay, int maxPartnersPerPallet, int rescueWindowDays,
                         MatchWeights weights, TransportInputs transport, SyntheticData syn) {
        public Params(Strategy strategy, int maxPalletsPerDay, int maxPartnersPerPallet, int rescueWindowDays,
                      MatchWeights weights, TransportInputs transport) {
            this(strategy, maxPalletsPerDay, maxPartnersPerPallet, rescueWindowDays, weights, transport, null);
        }

        public static Params defaults(Strategy s) { return new Params(s, 0, 2, 2, MatchWeights.defaults(), new TransportInputs()); }

        MatchWeights effectiveWeights() {
            MatchWeights w = weights == null ? MatchWeights.defaults() : weights;
            return strategy.transportAware ? w : new MatchWeights(w.timing(), 0, w.capacity(), 0);
        }
    }

    public static final int MIN_SPLIT_CASES = 5;

    private AllocationEngine() {}

    public static List<PalletAnalysis> candidatePool(List<PalletAnalysis> analyses) {
        return analyses.stream().filter(a -> !a.invalidQuantities() && a.availableCases() > 0
                && a.daysLeft() != null && a.daysLeft() > 0).collect(Collectors.toList());
    }

    public static List<PalletAnalysis> order(List<PalletAnalysis> pool, Ordering o) {
        List<PalletAnalysis> l = new ArrayList<>(pool);
        switch (o) {
            case URGENCY -> l.sort(UrgencyEngine.priorityOrder());
            case DONATION_DATE -> l.sort(Comparator.comparing((PalletAnalysis a) -> a.pallet().donationDateOnRecord(),
                    Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(a -> a.pallet().palletId()));
            case RECEIVED_DATE -> l.sort(Comparator.comparing((PalletAnalysis a) -> a.pallet().receivedDate(),
                    Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(a -> a.pallet().palletId()));
        }
        return l;
    }

    public static AllocationResult allocate(List<PalletAnalysis> analyses, DataSet ds, LocalDate analysisDate, Params prm) {
        MatchContext ctx = new MatchContext(analysisDate, prm.rescueWindowDays(), prm.effectiveWeights(), Set.of(),
                prm.transport(), prm.strategy().transportAware, prm.syn());
        MatchingEngine.Index ix = MatchingEngine.Index.of(ds);
        List<PalletAnalysis> ordered = order(candidatePool(analyses), prm.strategy().ordering);
        Map<String, TruckRun> trucks = ctx.transport.trucks.stream().collect(Collectors.toMap(t -> t.id, t -> t, (a, b) -> a));

        List<AllocationLine> lines = new ArrayList<>();
        List<UnmatchedPallet> unmatched = new ArrayList<>();
        List<String> processing = new ArrayList<>();
        int processed = 0;
        for (PalletAnalysis a : ordered) {
            Pallet p = a.pallet();
            boolean urgent = a.tier().isRescueCandidate();
            if (prm.maxPalletsPerDay() > 0 && processed >= prm.maxPalletsPerDay()) {
                if (urgent) unmatched.add(new UnmatchedPallet(p.palletId(), p.itemDescription(), p.category(), p.storage(),
                        a.tier().label, a.daysLeft(), a.availableCases(), a.availableLbsEstimate(), "Beyond daily processing capacity",
                        "Not reached: beyond the daily processing capacity of " + prm.maxPalletsPerDay() + " pallets",
                        List.of("Raise processing capacity or reprioritise", "Manual operations review")));
                continue;
            }
            processed++;
            processing.add(p.palletId());
            // Routine stock uses a processing slot but stays in normal portal ordering: the rescue plan does not place it.
            if (!urgent) continue;
            int remaining = a.availableCases();
            int rank = 0;
            List<PartnerMatch> lastMatches = List.of();
            // Re-evaluate after each assignment so capacities, trucks and planned trips stay current.
            while (remaining > 0 && rank < Math.max(1, prm.maxPartnersPerPallet())) {
                PalletAnalysis cur = withAvailable(a, remaining);
                Set<String> used = lines.stream().filter(l -> l.palletId().equals(p.palletId())).map(AllocationLine::partnerId).collect(Collectors.toSet());
                lastMatches = MatchingEngine.evaluate(cur, ds, ctx, ix);
                PartnerMatch m = lastMatches.stream().filter(x -> x.usable() && x.recommendedCases() > 0 && !used.contains(x.partnerId())).findFirst().orElse(null);
                if (m == null) break;
                int c = Math.min(remaining, m.recommendedCases());
                // Anti-fragmentation: a second split must carry at least 5 cases (or the whole remainder).
                if (rank >= 1 && c < Math.min(remaining, MIN_SPLIT_CASES)) break;
                rank++;
                double lbs = p.lbs() == null ? 0 : p.lbs() * c / p.casesOnHand();
                String rationale = "Rank " + rank + " of usable partners for this pallet (score " + m.score() + "/100: " + m.scoreBreakdown()
                        + "). " + m.transportLabel() + " via " + m.transportSource() + ".";
                lines.add(new AllocationLine(p.palletId(), p.itemDescription(), p.category(), p.storage(), p.location(), a.tier().label,
                        a.daysLeft(), m.partnerId(), m.partnerLabel(), m.zip(), m.town(), c, lbs, m.nextDistributionDate(), m.distributionType(),
                        m.transportClass(), m.transportLabel(), m.transportSource(), m.transportEvidence(), m.tripDate(), m.truckId(),
                        m.score(), m.status().equals("ELIGIBLE") ? "PROPOSED" : "CONDITIONAL", rationale, m.conditions(), m.verification(), rank));
                remaining -= c;
                double frac = (double) c / p.casesOnHand();
                ctx.usedPallets.merge(m.partnerId() + "|" + MatchingEngine.storageClass(p.storage()), frac, Double::sum);
                if (m.truckId() != null && trucks.containsKey(m.truckId())) ctx.usedTruck.merge(m.truckId(), frac, Double::sum);
                ctx.usedCases.merge(m.partnerId(), c, Integer::sum);
                if (TransportClass.DEDICATED.name().equals(m.transportClass()) && m.tripDate() != null)
                    ctx.plannedTrips.putIfAbsent(m.partnerId() + "|" + m.tripDate(), m.zip());
            }
            if (remaining > 0 && urgent) {
                double lbsLeft = p.lbs() == null ? 0 : p.lbs() * remaining / p.casesOnHand();
                boolean none = remaining == a.availableCases();
                String[] reason = none ? summarize(lastMatches) : new String[]{"Partly placed",
                        "Partly placed; " + remaining + " case(s) left after " + rank + " partner(s) (fragmentation limit or capacity)"};
                unmatched.add(new UnmatchedPallet(p.palletId(), p.itemDescription(), p.category(), p.storage(), a.tier().label,
                        a.daysLeft(), remaining, lbsLeft, reason[0], reason[1], escalation(a, ds, ctx)));
            }
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("analysisDate", analysisDate.toString());
        params.put("strategy", prm.strategy().name());
        params.put("maxPalletsPerDay", prm.maxPalletsPerDay() <= 0 ? "unlimited" : prm.maxPalletsPerDay());
        params.put("maxPartnersPerPallet", prm.maxPartnersPerPallet());
        params.put("rescueWindowDays", prm.rescueWindowDays());
        params.put("weights", prm.effectiveWeights());
        params.put("staffTrucks", ctx.transport.trucks.stream().filter(t -> !t.synthetic).count());
        params.put("syntheticTrucks", ctx.transport.trucks.stream().filter(t -> t.synthetic).count());
        params.put("syntheticDemoData", prm.syn() != null);
        params.put("staffPickups", ctx.transport.pickups.size());
        return new AllocationResult(prm.strategy().name(), prm.strategy().description, lines, unmatched, processing,
                withDistance(metrics(candidatePool(analyses), lines, unmatched, processed), lines, prm.syn(), ix), params);
    }

    /** SYNTHETIC straight-line km for dedicated round trips from the assumed warehouse; only with demo locations. */
    static Map<String, Object> withDistance(Map<String, Object> m, List<AllocationLine> lines, SyntheticData syn, MatchingEngine.Index ix) {
        if (syn == null) { m.put("estDedicatedKm", null); return m; }
        double km = 0;
        Set<String> seen = new HashSet<>();
        for (AllocationLine l : lines)
            if (TransportClass.DEDICATED.name().equals(l.transportClass()) && seen.add(l.partnerId() + "|" + l.tripDate())) {
                Double d = syn.kmFromWarehouse(l.partnerZip());
                if (d != null) km += 2 * d;
            }
        m.put("estDedicatedKm", Math.round(km));
        return m;
    }

    private static PalletAnalysis withAvailable(PalletAnalysis a, int avail) {
        if (avail == a.availableCases()) return a;
        return new PalletAnalysis(a.pallet(), a.exportAvailableCases(), a.locallyReservedCases(), avail, a.availableLbsEstimate(),
                a.daysLeft(), a.evidenceType(), a.evidenceText(), a.confidence(), a.tier(), a.rank(), a.lastUsefulDate(), a.flags(),
                a.verification(), a.nextAction(), a.explanation(), a.invalidQuantities());
    }

    static Map<String, Object> metrics(List<PalletAnalysis> pool, List<AllocationLine> lines, List<UnmatchedPallet> unmatched, int processed) {
        Set<String> urgentIds = pool.stream().filter(a -> a.tier().isRescueCandidate()).map(a -> a.pallet().palletId()).collect(Collectors.toSet());
        double urgentLbs = pool.stream().filter(a -> urgentIds.contains(a.pallet().palletId()))
                .mapToDouble(a -> a.availableLbsEstimate() == null ? 0 : a.availableLbsEstimate()).sum();
        double urgentAlloc = lines.stream().filter(l -> urgentIds.contains(l.palletId())).mapToDouble(l -> l.estLbs() == null ? 0 : l.estLbs()).sum();
        double totalAlloc = lines.stream().mapToDouble(l -> l.estLbs() == null ? 0 : l.estLbs()).sum();
        Set<String> critHigh = pool.stream().filter(a -> a.tier() == Tier.CRITICAL || a.tier() == Tier.HIGH).map(a -> a.pallet().palletId()).collect(Collectors.toSet());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("candidatePallets", pool.size());
        m.put("palletsProcessed", processed);
        m.put("urgentPallets", urgentIds.size());
        m.put("urgentPalletsReached", lines.stream().map(AllocationLine::palletId).filter(urgentIds::contains).distinct().count());
        m.put("criticalHighPallets", critHigh.size());
        m.put("criticalHighPalletsReached", lines.stream().map(AllocationLine::palletId).filter(critHigh::contains).distinct().count());
        m.put("urgentLbsAvailableEst", Math.round(urgentLbs));
        m.put("urgentLbsAllocatedEst", Math.round(urgentAlloc));
        m.put("urgentLbsUnallocatedEst", Math.round(urgentLbs - urgentAlloc));
        m.put("urgentCoveragePct", urgentLbs <= 0 ? 0 : Math.round(urgentAlloc / urgentLbs * 1000) / 10.0);
        m.put("totalLbsAllocatedEst", Math.round(totalAlloc));
        m.put("casesAllocated", lines.stream().mapToInt(AllocationLine::cases).sum());
        m.put("allocationLines", lines.size());
        m.put("proposedLines", lines.stream().filter(l -> l.status().equals("PROPOSED")).count());
        m.put("conditionalLines", lines.stream().filter(l -> l.status().equals("CONDITIONAL")).count());
        m.put("partnersUsed", lines.stream().map(AllocationLine::partnerId).distinct().count());
        for (TransportClass tc : TransportClass.values())
            m.put("trips_" + tc.name(), lines.stream().filter(l -> tc.name().equals(l.transportClass()))
                    .map(l -> l.partnerId() + "|" + l.tripDate()).distinct().count());
        m.put("dedicatedTripsRequired", m.get("trips_DEDICATED"));
        m.put("existingTripsUsed", m.get("trips_EXISTING_DELIVERY"));
        m.put("selfPickupsUsed", m.get("trips_SELF_PICKUP"));
        m.put("consolidatedStops", m.get("trips_CONSOLIDATED"));
        m.put("unknownTransport", m.get("trips_UNKNOWN"));
        Map<String, Long> lbsByTransport = new LinkedHashMap<>();
        for (TransportClass tc : TransportClass.values())
            lbsByTransport.put(tc.label, Math.round(lines.stream().filter(l -> tc.name().equals(l.transportClass())).mapToDouble(l -> l.estLbs() == null ? 0 : l.estLbs()).sum()));
        m.put("lbsByTransport", lbsByTransport);
        Map<String, Long> unmatchedCauses = new LinkedHashMap<>();
        for (UnmatchedPallet u : unmatched) unmatchedCauses.merge(u.cause(), Math.round(u.unallocatedLbs() == null ? 0 : u.unallocatedLbs()), Long::sum);
        m.put("unmatchedLbsByCause", unmatchedCauses);
        return m;
    }

    /** Returns {short cause, full reason}. */
    static String[] summarize(List<PartnerMatch> matches) {
        Map<String, Integer> c = new LinkedHashMap<>();
        for (PartnerMatch m : matches) {
            if (m.usable() && m.recommendedCases() > 0) continue;
            String r = m.exclusionReasons().isEmpty() ? "other" : m.exclusionReasons().get(0);
            c.merge(causeOf(r), 1, Integer::sum);
        }
        String top = mainCause(c);
        return new String[]{top, "No partner passed every mandatory check (" + c.entrySet().stream()
                .map(e -> e.getValue() + " partner(s): " + e.getKey()).collect(Collectors.joining("; ")) + ")"};
    }

    private static String mainCause(Map<String, Integer> c) {
        return c.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("other");
    }

    static String causeOf(String r) {
        if (r.startsWith("No distribution")) return "no distribution in the window";
        if (r.contains("cooler") || r.contains("freezer") || r.contains("cold storage")) return "no suitable cold storage";
        if (r.contains("already used") || r.contains("less than one case")) return "capacity already used by this plan";
        if (r.contains("unplanned")) return "cannot take unplanned loads";
        if (r.contains("staff review") || r.contains("no usable date")) return "pallet needs staff review";
        return r;
    }

    static List<String> escalation(PalletAnalysis a, DataSet ds, MatchContext ctx) {
        List<String> esc = new ArrayList<>();
        LocalDate end = MatchingEngine.windowEnd(a, ctx);
        List<DistributionEvent> mm = ds.events().stream().filter(e -> !e.cancelled() && e.distributionType().toLowerCase().contains("mobile market")
                && end != null && !e.date().isBefore(ctx.analysisDate) && !e.date().isAfter(end)).toList();
        if (!mm.isEmpty()) esc.add("Mobile market " + mm.get(0).date() + " hosted by " + mm.get(0).partnerId() + " (verify room for extra pallets)");
        else esc.add("No mobile market in the calendar by " + end + ": ask Programs about adding stock to a later one");
        esc.add("Phone other partners outside the plan (manual)");
        esc.add("Offer to Houston Food Bank or another food bank (manual; their availability is not in the data)");
        esc.add("Manual operations review");
        return esc;
    }
}
