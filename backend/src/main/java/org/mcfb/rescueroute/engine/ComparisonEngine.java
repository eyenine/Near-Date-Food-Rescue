package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.transport.SyntheticData;
import org.mcfb.rescueroute.transport.TransportInputs;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Controlled comparisons under identical inventory, pool, eligibility, partner/truck capacities, window and daily
 * processing capacity. Results are MODELLED from sample exports: potentially rescuable pounds and modelled trips,
 * not measured waste, fuel or cost savings.
 */
public final class ComparisonEngine {
    private ComparisonEngine() {}

    public static Map<String, Object> compare(List<PalletAnalysis> analyses, DataSet ds, LocalDate date, int maxPallets,
                                              int maxPartners, int window, MatchWeights w, TransportInputs ti, SyntheticData syn) {
        AllocationResult joint = run(analyses, ds, date, AllocationEngine.Strategy.JOINT, maxPallets, maxPartners, window, w, ti, syn);
        AllocationResult partnerOnly = run(analyses, ds, date, AllocationEngine.Strategy.PARTNER_ONLY, maxPallets, maxPartners, window, w, ti, syn);
        AllocationResult donation = run(analyses, ds, date, AllocationEngine.Strategy.DONATION_DATE_FIRST, maxPallets, maxPartners, window, w, ti, syn);
        AllocationResult received = run(analyses, ds, date, AllocationEngine.Strategy.RECEIVED_DATE_FIRST, maxPallets, maxPartners, window, w, ti, syn);

        List<PalletAnalysis> pool = AllocationEngine.candidatePool(analyses);
        List<PalletAnalysis> pOrder = AllocationEngine.order(pool, AllocationEngine.Ordering.URGENCY);
        List<PalletAnalysis> bOrder = AllocationEngine.order(pool, AllocationEngine.Ordering.DONATION_DATE);
        List<PalletAnalysis> fOrder = AllocationEngine.order(pool, AllocationEngine.Ordering.RECEIVED_DATE);
        Map<String, Integer> pRank = rank(pOrder), bRank = rank(bOrder), fRank = rank(fOrder);

        List<Map<String, Object>> rankChanges = new ArrayList<>();
        for (PalletAnalysis a : pOrder) if (a.tier().isRescueCandidate()) rankChanges.add(row(a, pRank, bRank, fRank, date));
        List<Map<String, Object>> routineTop = new ArrayList<>();
        int topN = maxPallets > 0 ? maxPallets : 20;
        for (int i = 0; i < Math.min(topN, bOrder.size()); i++)
            if (bOrder.get(i).tier() == Tier.ROUTINE) routineTop.add(row(bOrder.get(i), pRank, bRank, fRank, date));
        List<Map<String, Object>> sorted = new ArrayList<>();
        for (PalletAnalysis a : analyses) if (a.pallet().isSorted()) sorted.add(row(a, pRank, bRank, fRank, date));

        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> transport = new LinkedHashMap<>();
        transport.put("joint", joint.metrics());
        transport.put("partnerOnly", partnerOnly.metrics());
        transport.put("jointDescription", joint.strategyDescription());
        transport.put("partnerOnlyDescription", partnerOnly.strategyDescription());
        out.put("transportComparison", transport);
        Map<String, Object> dateCmp = new LinkedHashMap<>();
        dateCmp.put("shelfLifeAware", joint.metrics());
        dateCmp.put("donationDateFirst", donation.metrics());
        dateCmp.put("receivedDateFirst", received.metrics());
        dateCmp.put("rankChanges", rankChanges);
        dateCmp.put("donationFirstPicksThatAreRoutine", routineTop);
        dateCmp.put("sortedItems", sorted);
        out.put("dateComparison", dateCmp);
        out.put("parameters", joint.parameters());
        out.put("disclaimer", "Modelled with the sample exports under identical constraints: potentially rescuable pounds and modelled trips. "
                + "Not measured food-waste reduction, fuel or cost savings; the baselines do not capture everything staff actually know or do.");
        return out;
    }

    private static AllocationResult run(List<PalletAnalysis> an, DataSet ds, LocalDate d, AllocationEngine.Strategy s, int maxPallets,
                                        int maxPartners, int window, MatchWeights w, TransportInputs ti, SyntheticData syn) {
        return AllocationEngine.allocate(an, ds, d, new AllocationEngine.Params(s, maxPallets, maxPartners, window, w, ti, syn));
    }

    private static Map<String, Integer> rank(List<PalletAnalysis> l) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < l.size(); i++) m.put(l.get(i).pallet().palletId(), i + 1);
        return m;
    }

    private static Map<String, Object> row(PalletAnalysis a, Map<String, Integer> p, Map<String, Integer> b, Map<String, Integer> f, LocalDate date) {
        Map<String, Object> m = new LinkedHashMap<>();
        String id = a.pallet().palletId();
        m.put("palletId", id);
        m.put("item", a.pallet().itemDescription());
        m.put("category", a.pallet().category());
        m.put("tier", a.tier().label);
        m.put("daysLeft", a.daysLeft());
        m.put("evidence", a.evidenceType());
        m.put("donationDate", String.valueOf(a.pallet().donationDateOnRecord()));
        m.put("receivedDate", String.valueOf(a.pallet().receivedDate()));
        m.put("sortedOn", a.pallet().sortedOn() == null ? null : a.pallet().sortedOn().toString());
        m.put("daysSinceDonation", a.pallet().donationDateOnRecord() == null ? null : ChronoUnit.DAYS.between(a.pallet().donationDateOnRecord(), date));
        m.put("availableLbsEst", a.availableLbsEstimate() == null ? null : Math.round(a.availableLbsEstimate()));
        m.put("proposedRank", p.get(id));
        m.put("donationRank", b.get(id));
        m.put("receivedRank", f.get(id));
        return m;
    }
}
