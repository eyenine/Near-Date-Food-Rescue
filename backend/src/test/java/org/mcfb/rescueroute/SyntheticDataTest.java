package org.mcfb.rescueroute;

import org.junit.jupiter.api.Test;
import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.engine.*;
import org.mcfb.rescueroute.transport.SyntheticData;
import org.mcfb.rescueroute.transport.SyntheticLoader;
import org.mcfb.rescueroute.transport.TransportInputs;
import org.mcfb.rescueroute.transport.TruckRun;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mcfb.rescueroute.Fixtures.*;

/** The SYNTHETIC demo layer must obey the same hard rules and must not change anything when switched off. */
class SyntheticDataTest {

    static final String BREAD = "PID1,B3001,BREAD ASST,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,10,200,D-01-1,yes,0\n"
            + "PID3,B3001,BREAD ASST,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,10,200,D-01-2,yes,0\n";

    private static List<PalletAnalysis> analyze(DataSet ds, LocalDate d) {
        return UrgencyEngine.analyze(ds.pallets(), ds.snapshotDate(), d, UrgencyConfig.defaults(), Map.of());
    }

    private static SyntheticData syn(List<TruckRun> trucks, Map<String, SyntheticData.Preference> prefs) {
        return new SyntheticData(trucks, prefs, Map.of("77301", new double[]{30.316, -95.454}), new double[]{30.3, -95.45}, "test");
    }

    @Test
    void syntheticPreferenceExcludesPartner() {
        DataSet ds = build(BREAD, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        var pref = new SyntheticData.Preference(Set.of("Bakery"), Set.of(), null);
        PalletAnalysis a = analyze(ds, SNAP).stream().filter(x -> x.pallet().palletId().equals("PID1")).findFirst().orElseThrow();
        PartnerMatch m = MatchingEngine.evaluate(a, ds, new MatchContext(SNAP, 2, null, null, null, true, syn(List.of(), Map.of("P-1", pref)))).get(0);
        assertEquals("EXCLUDED", m.status());
        assertTrue(m.exclusionReasons().stream().anyMatch(r -> r.contains("SYNTHETIC preference")));
        // demo off: same partner is usable
        assertNotEquals("EXCLUDED", MatchingEngine.evaluate(a, ds, new MatchContext(SNAP, 2, null, null, null, true)).get(0).status());
    }

    @Test
    void syntheticSameDayCaseLimitIsHard() {
        DataSet ds = build(BREAD, partner("P-1", "Pickup at MCFB dock", "yes", "no", "4", "9", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        var pref = new SyntheticData.Preference(Set.of(), Set.of(), 12);
        AllocationResult r = AllocationEngine.allocate(analyze(ds, SNAP), ds, SNAP, new AllocationEngine.Params(AllocationEngine.Strategy.JOINT, 0, 2, 2,
                MatchWeights.defaults(), new TransportInputs(), syn(List.of(), Map.of("P-1", pref))));
        assertTrue(r.lines().stream().filter(l -> l.partnerId().equals("P-1")).mapToInt(AllocationLine::cases).sum() <= 12);
    }

    @Test
    void syntheticTruckCapacityIsHard() {
        DataSet ds = build(BREAD, partner("P-1", "Delivery", "yes", "no", "4", "9", "yes", "77301"), event("2026-12-12", "P-1", "no"), null, null);
        TruckRun t = new TruckRun(); t.id = "SYN-T"; t.date = "2026-12-11"; t.stopPartnerIds = List.of("P-1"); t.spareCapacityPallets = 0.5; t.refrigerated = false; t.synthetic = true;
        AllocationResult r = AllocationEngine.allocate(analyze(ds, SNAP), ds, SNAP, new AllocationEngine.Params(AllocationEngine.Strategy.JOINT, 0, 2, 2,
                MatchWeights.defaults(), new TransportInputs(), syn(List.of(t), Map.of())));
        int onTruck = r.lines().stream().filter(l -> "SYN-T".equals(l.truckId())).mapToInt(AllocationLine::cases).sum();
        assertEquals(5, onTruck, "0.5 spare pallets x 10 cases");
        assertTrue(r.lines().stream().filter(l -> "SYN-T".equals(l.truckId())).allMatch(l -> l.transportSource().contains("SYNTHETIC")), "synthetic routes are labelled");
    }

    @Test
    void demoOffLeavesRealResultsUnchanged_andDemoOnKeepsHardRules() {
        DataSet ds = real();
        List<PalletAnalysis> an = analyze(ds, SNAP);
        AllocationResult base = AllocationEngine.allocate(an, ds, SNAP, AllocationEngine.Params.defaults(AllocationEngine.Strategy.JOINT));
        AllocationResult off = AllocationEngine.allocate(an, ds, SNAP, new AllocationEngine.Params(AllocationEngine.Strategy.JOINT, 0, 2, 2, MatchWeights.defaults(), new TransportInputs(), null));
        assertEquals(base.lines().size(), off.lines().size());
        assertEquals(base.metrics().get("urgentLbsAllocatedEst"), off.metrics().get("urgentLbsAllocatedEst"));
        assertTrue(base.lines().stream().noneMatch(l -> String.valueOf(l.transportSource()).contains("SYNTHETIC")), "no synthetic evidence when the demo is off");

        SyntheticData sd = SyntheticLoader.load(null); // bundled copy
        assertFalse(sd.trucks().isEmpty());
        assertNotNull(sd.warehouse());
        for (AllocationEngine.Strategy s : AllocationEngine.Strategy.values()) {
            AllocationResult on = AllocationEngine.allocate(an, ds, SNAP, new AllocationEngine.Params(s, 0, 2, 2, MatchWeights.defaults(), new TransportInputs(), sd));
            Map<String, Integer> per = new HashMap<>();
            on.lines().forEach(l -> per.merge(l.palletId(), l.cases(), Integer::sum));
            an.forEach(a -> assertTrue(per.getOrDefault(a.pallet().palletId(), 0) <= a.availableCases(), s + " " + a.pallet().palletId()));
            Map<String, Integer> perTruck = new HashMap<>();
            on.lines().stream().filter(l -> l.truckId() != null).forEach(l -> perTruck.merge(l.truckId(), l.cases(), Integer::sum));
            if (s == AllocationEngine.Strategy.JOINT) assertFalse(perTruck.isEmpty(), "joint plan uses at least one synthetic route");
        }
    }
}
