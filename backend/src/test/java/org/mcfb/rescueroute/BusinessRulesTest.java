package org.mcfb.rescueroute;

import org.junit.jupiter.api.Test;
import org.mcfb.rescueroute.data.DataLoadException;
import org.mcfb.rescueroute.data.DataLoader;
import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.engine.*;
import org.mcfb.rescueroute.offers.*;
import org.mcfb.rescueroute.transport.TransportInputs;
import org.mcfb.rescueroute.transport.TruckRun;

import java.io.StringReader;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mcfb.rescueroute.Fixtures.*;

/** Critical MCFB business rules. Fixture rows are synthetic test data, not real records. */
class BusinessRulesTest {

    static final String BREAD = "PID1,B3001,BREAD ASST,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,,1,category shelf life (our estimate),50,1000,D-01-1,yes,10\n";
    static final String MILK = "PID2,D1001,MILK,Dairy,Refrigerated,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,40,800,C-01-1,yes,0\n";

    private List<PalletAnalysis> analyze(DataSet ds, LocalDate d) {
        return UrgencyEngine.analyze(ds.pallets(), ds.snapshotDate(), d, UrgencyConfig.defaults(), Map.of());
    }

    private PalletAnalysis one(DataSet ds, String id) {
        return analyze(ds, SNAP).stream().filter(a -> a.pallet().palletId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void existingCommitmentsAreSubtracted() {
        DataSet ds = build(BREAD, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        PalletAnalysis a = one(ds, "PID1");
        assertEquals(40, a.availableCases(), "50 on hand - 10 on open orders");
        assertEquals(800.0, a.availableLbsEstimate(), 0.01, "lbs pro-rated to uncommitted cases (estimate)");
    }

    @Test
    void allocationNeverExceedsAvailableInventory_realData() {
        DataSet ds = real();
        List<PalletAnalysis> an = analyze(ds, SNAP);
        for (AllocationEngine.Strategy s : AllocationEngine.Strategy.values()) {
            AllocationResult r = AllocationEngine.allocate(an, ds, SNAP, AllocationEngine.Params.defaults(s));
            Map<String, Integer> byPallet = r.lines().stream().collect(Collectors.groupingBy(AllocationLine::palletId, Collectors.summingInt(AllocationLine::cases)));
            for (PalletAnalysis a : an) {
                int alloc = byPallet.getOrDefault(a.pallet().palletId(), 0);
                assertTrue(alloc <= a.availableCases(), s + " over-allocated " + a.pallet().palletId());
                assertTrue(alloc <= Math.max(0, a.pallet().casesOnHand() - a.pallet().casesOnOpenOrders()), "existing orders must stay untouched");
            }
            assertTrue(r.lines().stream().allMatch(l -> l.cases() > 0), "whole positive cases only");
        }
    }

    @Test
    void knownPartnerCapacityRespectedAcrossPallets_realData() {
        DataSet ds = real();
        List<PalletAnalysis> an = analyze(ds, SNAP);
        Map<String, PalletAnalysis> byId = an.stream().collect(Collectors.toMap(a -> a.pallet().palletId(), a -> a));
        AllocationResult r = AllocationEngine.allocate(an, ds, SNAP, AllocationEngine.Params.defaults(AllocationEngine.Strategy.JOINT));
        Map<String, Double> used = new HashMap<>();
        for (AllocationLine l : r.lines()) {
            PalletAnalysis a = byId.get(l.palletId());
            used.merge(l.partnerId() + "|" + MatchingEngine.storageClass(l.storage()), (double) l.cases() / a.pallet().casesOnHand(), Double::sum);
        }
        ds.partners().forEach(p -> {
            assertTrue(used.getOrDefault(p.partnerId() + "|COLD", 0.0) <= (p.coldStoragePallets() == null ? 1e9 : p.coldStoragePallets()) + 1e-6, p.partnerId() + " cold");
            assertTrue(used.getOrDefault(p.partnerId() + "|DRY", 0.0) <= (p.dryStoragePallets() == null || p.dryStoragePallets() == 0 ? 1e9 : p.dryStoragePallets()) + 1e-6, p.partnerId() + " dry");
        });
    }

    @Test
    void knownPartnerCapacityRespected_fixture() {
        // two 10-case refrigerated pallets; partner holds 1 cold pallet -> at most one pallet-equivalent in total
        String inv = "PIDA,X,MILK,Dairy,Refrigerated,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,10,100,C-1,yes,0\n"
                + "PIDB,X,MILK,Dairy,Refrigerated,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,10,100,C-2,yes,0\n";
        DataSet ds = build(inv, partner("P-1", "Pickup at MCFB dock", "yes", "no", "1", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        AllocationResult r = AllocationEngine.allocate(analyze(ds, SNAP), ds, SNAP, AllocationEngine.Params.defaults(AllocationEngine.Strategy.JOINT));
        assertEquals(10, r.lines().stream().mapToInt(AllocationLine::cases).sum());
        assertEquals(1, r.unmatched().size());
    }

    @Test
    void knownVehicleCapacityRespected() {
        String inv = "PIDA,X,BREAD,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,10,100,D-1,yes,0\n"
                + "PIDB,X,BREAD,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,2026-12-12,1,label,10,100,D-2,yes,0\n";
        DataSet ds = build(inv, partner("P-1", "Delivery", "yes", "no", "4", "9", "yes", "77301"), event("2026-12-12", "P-1", "no"), null, null);
        TransportInputs ti = new TransportInputs();
        TruckRun t = new TruckRun(); t.id = "TRK-1"; t.date = "2026-12-11"; t.stopPartnerIds = List.of("P-1"); t.spareCapacityPallets = 0.5;
        ti.trucks.add(t);
        AllocationResult r = AllocationEngine.allocate(analyze(ds, SNAP), ds, SNAP,
                new AllocationEngine.Params(AllocationEngine.Strategy.JOINT, 0, 2, 2, MatchWeights.defaults(), ti));
        int onTruck = r.lines().stream().filter(l -> "TRK-1".equals(l.truckId())).mapToInt(AllocationLine::cases).sum();
        assertEquals(5, onTruck, "0.5 spare pallets x 10 cases");
        assertTrue(r.lines().stream().filter(l -> l.truckId() == null).allMatch(l -> !"EXISTING_DELIVERY".equals(l.transportClass())),
                "stock beyond the truck must not be shown as riding on it");
    }

    @Test
    void incompatibleStorageIsExcluded() {
        DataSet ds = build(MILK, partner("P-1", "Pickup at MCFB dock", "no", "no", "0", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        PartnerMatch m = MatchingEngine.evaluate(one(ds, "PID2"), ds, new MatchContext(SNAP, 2, null, null, null, true)).get(0);
        assertEquals("EXCLUDED", m.status());
        assertEquals(0.0, m.score());
        assertTrue(m.exclusionReasons().stream().anyMatch(r -> r.contains("No cooler")));
    }

    @Test
    void lateDistributionIsNotEligible() {
        // bread has 1 day left: a distribution on Dec 14 is after the window
        DataSet ds = build(BREAD, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-14", "P-1", "no"), null, null);
        PartnerMatch m = MatchingEngine.evaluate(one(ds, "PID1"), ds, new MatchContext(SNAP, 2, null, null, null, true)).get(0);
        assertEquals("EXCLUDED", m.status());
        assertTrue(m.exclusionReasons().get(0).startsWith("No distribution"));
        // and a cancelled distribution inside the window does not count either
        DataSet ds2 = build(BREAD, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "yes"), null, null);
        assertEquals("EXCLUDED", MatchingEngine.evaluate(one(ds2, "PID1"), ds2, new MatchContext(SNAP, 2, null, null, null, true)).get(0).status());
    }

    @Test
    void missingDatesAreFlagged() {
        String inv = "PID9,X,MIXED GOODS,Non-food / mixed goods,Dry,Food drive,2026-12-01,2026-12-01,,,,n/a,10,100,D-1,yes,0\n";
        DataSet ds = build(inv, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        PalletAnalysis a = one(ds, "PID9");
        assertEquals(Tier.UNKNOWN, a.tier());
        assertNull(a.daysLeft(), "no shelf life is invented");
        assertTrue(a.flags().stream().anyMatch(f -> f.startsWith("Missing date")));
        assertTrue(AllocationEngine.candidatePool(List.of(a)).isEmpty(), "unknown-date pallets are never auto-allocated");
    }

    @Test
    void sortingDoesNotResetShelfLife() {
        // donated Dec 6, sorted/received Dec 9; category estimate says -2 days at snapshot
        String inv = "PIDS,M3000,MIXED PRODUCE BOX,Produce,Refrigerated,Retail rescue,2026-12-09,2026-12-06,2026-12-09,,-2,category shelf life (our estimate),20,500,C-1,yes,0\n"
                + "PIDO,P1,ONIONS,Produce,Dry,Retail rescue,2026-12-07,2026-12-07,,,20,category shelf life (our estimate),20,500,D-1,yes,0\n";
        DataSet ds = build(inv, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        PalletAnalysis s = one(ds, "PIDS");
        assertEquals(-2, s.daysLeft(), "days left comes from the estimate, not from the newer received date");
        assertEquals(Tier.STAFF_REVIEW, s.tier());
        assertTrue(s.flags().stream().anyMatch(f -> f.contains("shelf life NOT reset")));
        assertTrue(s.flags().stream().anyMatch(f -> f.contains("received-date FIFO")));
        // shifting the analysis date shifts the estimate
        PalletAnalysis later = analyze(ds, SNAP.plusDays(2)).stream().filter(x -> x.pallet().palletId().equals("PIDO")).findFirst().orElseThrow();
        assertEquals(18, later.daysLeft());
    }

    @Test
    void invalidQuantitiesAreFlagged() {
        String inv = "PIDN,X,BREAD,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,,1,category shelf life (our estimate),-5,100,D-1,yes,0\n"
                + "PIDQ,X,BREAD,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,,1,category shelf life (our estimate),5,100,D-1,yes,9\n"
                + "PIDZ,X,BREAD,Bakery,Dry,Retail rescue,2026-12-10,2026-12-10,,,1,category shelf life (our estimate),abc,100,D-1,yes,0\n";
        DataSet ds = build(inv, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, null);
        for (String id : List.of("PIDN", "PIDQ", "PIDZ")) {
            PalletAnalysis a = one(ds, id);
            assertTrue(a.invalidQuantities(), id);
            assertEquals(0, a.availableCases(), id);
        }
        assertTrue(one(ds, "PIDQ").flags().stream().anyMatch(f -> f.contains("exceed")));
    }

    @Test
    void missingTransportationIsFlagged_andHistoricalPickupsAreNotConfirmedTrips() {
        String pickups = "2026-11-30,Mon,S-01,Chain A,Large grocery,77301,Partner P-1,Bakery,300,Partner email,2026-12-01,1,,yes\n";
        DataSet ds = build(BREAD, partner("P-1", "Pickup at MCFB dock", "yes", "no", "2", "3", "yes", "77301"), event("2026-12-11", "P-1", "no"), null, pickups);
        PartnerMatch m = MatchingEngine.evaluate(one(ds, "PID1"), ds, new MatchContext(SNAP, 2, null, null, null, true)).get(0);
        assertEquals("UNKNOWN", m.transportClass(), "a historical store pickup is not a confirmed future trip");
        assertEquals("CONDITIONAL", m.status());
        assertTrue(m.missingInfo().contains("confirmed transportation"));
        assertTrue(m.transportEvidence().contains("not a confirmed future trip"));
    }

    @Test
    void scheduledOrderGivesExistingDelivery_andNoTripGivesDedicated() {
        String partners = partner("P-1", "Delivery", "yes", "no", "2", "3", "yes", "77301") + partner("P-2", "Delivery", "yes", "no", "2", "3", "yes", "77999").replace("77999,Conroe", "77999,Willis");
        String orders = "SO1,P-1,2026-12-08 10:00,2026-12-11,Delivery,08:30,Confirmed,,1,10,100\n";
        DataSet ds = build(BREAD, partners, event("2026-12-11", "P-1", "no") + event("2026-12-11", "P-2", "no"), orders, null);
        Map<String, PartnerMatch> m = MatchingEngine.evaluate(one(ds, "PID1"), ds, new MatchContext(SNAP, 2, null, null, null, true))
                .stream().collect(Collectors.toMap(PartnerMatch::partnerId, x -> x));
        assertEquals("EXISTING_DELIVERY", m.get("P-1").transportClass());
        assertEquals("DEDICATED", m.get("P-2").transportClass());
        assertTrue(m.get("P-1").score() > m.get("P-2").score());
    }

    private OfferService offers(int available) {
        return new OfferService(null, id -> id.equals("PID1") ? available : null);
    }

    private Offer req(String partner, int cases) {
        Offer o = new Offer(); o.palletId = "PID1"; o.partnerId = partner; o.cases = cases; return o;
    }

    @Test
    void activeOffersCannotDoubleReserve() {
        OfferService s = offers(40);
        s.create(req("P-1", 30));
        OfferException e = assertThrows(OfferException.class, () -> s.create(req("P-2", 11)));
        assertTrue(e.getMessage().contains("Only 10"));
        assertThrows(OfferException.class, () -> s.create(req("P-1", 1)), "duplicate active offer to the same partner");
        s.create(req("P-2", 10));
        assertEquals(40, s.reservations(null).get("PID1"));
    }

    @Test
    void declinedOrCancelledOffersReleaseReservations() {
        OfferService s = offers(40);
        Offer o = s.create(req("P-1", 40));
        for (String c : OfferService.CHECKS) o.checks.put(c, true);
        s.update(o.id, o);
        s.transition(o.id, OfferStatus.STAFF_APPROVED, null);
        s.transition(o.id, OfferStatus.DRAFT_PREPARED, null);
        s.transition(o.id, OfferStatus.OFFER_SENT, "sent by phone (demo)");
        assertEquals(0, s.freeCases("PID1", null));
        s.transition(o.id, OfferStatus.DECLINED, "partner declined (demo)");
        assertEquals(40, s.freeCases("PID1", null));
        Offer o2 = s.create(req("P-2", 40));
        s.transition(o2.id, OfferStatus.CANCELLED, null);
        assertEquals(40, s.freeCases("PID1", null));
        assertTrue(s.audit().stream().anyMatch(a -> a.note() != null && a.note().contains("released")));
    }

    @Test
    void approvalRequiresAllStaffChecks() {
        OfferService s = offers(40);
        Offer o = s.create(req("P-1", 5));
        assertThrows(OfferException.class, () -> s.transition(o.id, OfferStatus.STAFF_APPROVED, null));
        assertThrows(OfferException.class, () -> s.transition(o.id, OfferStatus.OFFER_SENT, null), "cannot skip approval");
    }

    @Test
    void emptyOrMissingColumnsGiveUnderstandableErrors() {
        Map<String, String> files = new HashMap<>();
        files.put(DataLoader.INVENTORY, "pallet_id,item_code\nPID1,X\n");
        files.put(DataLoader.PARTNERS, PARTNER_HEADER);
        files.put(DataLoader.CALENDAR, CAL_HEADER);
        DataLoadException e = assertThrows(DataLoadException.class, () -> DataLoader.load(n -> files.containsKey(n) ? new StringReader(files.get(n)) : null, SNAP, "t"));
        assertTrue(e.getMessage().contains("missing required column") && e.getMessage().contains("cases_on_hand"), e.getMessage());
        files.put(DataLoader.INVENTORY, "");
        e = assertThrows(DataLoadException.class, () -> DataLoader.load(n -> files.containsKey(n) ? new StringReader(files.get(n)) : null, SNAP, "t"));
        assertTrue(e.getMessage().contains("empty"), e.getMessage());
        files.put(DataLoader.INVENTORY, INV_HEADER);
        e = assertThrows(DataLoadException.class, () -> DataLoader.load(n -> files.containsKey(n) ? new StringReader(files.get(n)) : null, SNAP, "t"));
        assertTrue(e.getMessage().contains("no pallet rows"), e.getMessage());
        files.remove(DataLoader.PARTNERS);
        files.put(DataLoader.INVENTORY, INV_HEADER + BREAD);
        e = assertThrows(DataLoadException.class, () -> DataLoader.load(n -> files.containsKey(n) ? new StringReader(files.get(n)) : null, SNAP, "t"));
        assertTrue(e.getMessage().contains("shared_partners.csv was not found"), e.getMessage());
    }

    @Test
    void strategiesShareIdenticalConstraints_realData() {
        DataSet ds = real();
        List<PalletAnalysis> an = analyze(ds, SNAP);
        Map<String, AllocationResult> runs = new LinkedHashMap<>();
        for (AllocationEngine.Strategy s : AllocationEngine.Strategy.values())
            runs.put(s.name(), AllocationEngine.allocate(an, ds, SNAP, new AllocationEngine.Params(s, 20, 2, 2, MatchWeights.defaults(), new TransportInputs())));
        Set<Object> pools = runs.values().stream().map(r -> r.metrics().get("candidatePallets")).collect(Collectors.toSet());
        assertEquals(1, pools.size(), "same candidate pool");
        for (AllocationResult r : runs.values()) {
            assertEquals(20, r.parameters().get("maxPalletsPerDay"));
            assertEquals(2, r.parameters().get("rescueWindowDays"));
            assertTrue(r.processingOrder().size() <= 20);
            // every line must also pass the mandatory checks under a fresh context (same eligibility rules)
            for (AllocationLine l : r.lines()) {
                PalletAnalysis a = an.stream().filter(x -> x.pallet().palletId().equals(l.palletId())).findFirst().orElseThrow();
                PartnerMatch m = MatchingEngine.evaluate(a, ds, new MatchContext(SNAP, 2, null, null, null, true)).stream()
                        .filter(x -> x.partnerId().equals(l.partnerId())).findFirst().orElseThrow();
                assertTrue(m.usable(), r.strategy() + " line " + l.palletId() + "->" + l.partnerId() + " " + m.exclusionReasons());
            }
        }
    }

    @Test
    void realDataSnapshotLoadsAsDocumented() {
        DataSet ds = real();
        assertEquals(309, ds.pallets().size());
        assertEquals(95, ds.partners().size());
        assertEquals(437, ds.events().size());
        assertEquals(70, ds.storeCount());
        PalletAnalysis bread = analyze(ds, SNAP).stream().filter(a -> a.pallet().palletId().equals("PID487623")).findFirst().orElseThrow();
        assertEquals(40, bread.availableCases());
        assertEquals(Tier.CRITICAL, bread.tier());
    }
}
