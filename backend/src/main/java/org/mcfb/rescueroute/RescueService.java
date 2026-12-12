package org.mcfb.rescueroute;

import org.mcfb.rescueroute.config.RescueRouteProperties;
import org.mcfb.rescueroute.data.DataRepository;
import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.engine.*;
import org.mcfb.rescueroute.model.*;
import org.mcfb.rescueroute.offers.OfferService;
import org.mcfb.rescueroute.transport.SyntheticData;
import org.mcfb.rescueroute.transport.SyntheticLoader;
import org.mcfb.rescueroute.transport.TransportStore;
import org.springframework.stereotype.Service;

import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/** Facade wiring the data snapshot, the engines and the local offer book. */
@Service
public class RescueService {

    private final DataRepository repo;
    private final OfferService offers;
    private final TransportStore transport;
    private final String syntheticDir;
    private volatile SyntheticData synthetic;

    public RescueService(DataRepository repo, RescueRouteProperties props) {
        this.repo = repo;
        this.offers = new OfferService(props.stateFile() == null ? null : Paths.get(props.stateFile()), this::exportAvailable);
        String sf = props.stateFile() == null ? null : props.stateFile();
        this.syntheticDir = props.syntheticDir();
        this.transport = new TransportStore(sf == null ? null : Paths.get(sf).resolveSibling("transport-inputs.json"));
    }

    public TransportStore transport() { return transport; }

    /** SYNTHETIC demo data, loaded on first use. */
    public SyntheticData synthetic() {
        if (synthetic == null) synthetic = SyntheticLoader.load(syntheticDir);
        return synthetic;
    }

    public DataSet data() { return repo.get(); }
    public OfferService offers() { return offers; }
    public DataRepository repo() { return repo; }

    private Integer exportAvailable(String palletId) {
        return data().pallets().stream().filter(p -> p.palletId().equals(palletId)).findFirst()
                .map(UrgencyEngine::exportAvailableCases).orElse(null);
    }

    public List<PalletAnalysis> analyses(LocalDate date, UrgencyConfig cfg) {
        DataSet ds = data();
        return UrgencyEngine.analyze(ds.pallets(), ds.snapshotDate(), date, cfg, offers.reservations(null));
    }

    public PalletAnalysis analysis(String palletId, LocalDate date, UrgencyConfig cfg) {
        return analyses(date, cfg).stream().filter(a -> a.pallet().palletId().equals(palletId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown pallet " + palletId));
    }

    public List<PartnerMatch> matches(String palletId, LocalDate date, UrgencyConfig cfg, int window, MatchWeights w, Set<String> exclude, SyntheticData syn) {
        PalletAnalysis a = analysis(palletId, date, cfg);
        return MatchingEngine.evaluate(a, data(), new MatchContext(date, window, w, exclude, transport.get(), true, syn));
    }

    public AllocationResult plan(LocalDate date, UrgencyConfig cfg, AllocationEngine.Params prm) {
        return AllocationEngine.allocate(analyses(date, cfg), data(), date, prm);
    }

    public Map<String, Object> compare(LocalDate date, UrgencyConfig cfg, int maxPallets, int maxPartners, int window, MatchWeights w, SyntheticData syn) {
        return ComparisonEngine.compare(analyses(date, cfg), data(), date, maxPallets, maxPartners, window, w, transport.get(), syn);
    }

    /** Distribution activity per day from the calendar (non-cancelled vs cancelled). */
    public List<Map<String, Object>> activity(LocalDate from, int days) {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Partner> partners = data().partnersById();
        for (int i = 0; i < days; i++) {
            LocalDate d = from.plusDays(i);
            List<DistributionEvent> ev = data().events().stream().filter(e -> e.date().equals(d)).toList();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.toString());
            m.put("weekday", d.getDayOfWeek().toString().substring(0, 3));
            m.put("distributions", ev.stream().filter(e -> !e.cancelled()).count());
            m.put("cancelled", ev.stream().filter(DistributionEvent::cancelled).count());
            m.put("households", ev.stream().filter(e -> !e.cancelled()).mapToInt(e -> e.expectedHouseholds() == null ? 0 : e.expectedHouseholds()).sum());
            m.put("withCooler", ev.stream().filter(e -> !e.cancelled()).filter(e -> {
                Partner p = partners.get(e.partnerId()); return p != null && Boolean.TRUE.equals(p.hasCooler()); }).count());
            m.put("withFreezer", ev.stream().filter(e -> !e.cancelled()).filter(e -> {
                Partner p = partners.get(e.partnerId()); return p != null && Boolean.TRUE.equals(p.hasFreezer()); }).count());
            out.add(m);
        }
        return out;
    }

    /** What transportation information exists, per day: scheduled deliveries/pickups from p3_orders plus staff inputs. */
    public Map<String, Object> transportOverview(LocalDate from, int days, SyntheticData syn) {
        DataSet ds = data();
        Map<String, Partner> partners = ds.partnersById();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ScheduledOrder o : ds.orders()) {
            if (o.requestedDate().isBefore(from) || o.requestedDate().isAfter(from.plusDays(days - 1))) continue;
            Partner p = partners.get(o.partnerId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", o.requestedDate().toString()); m.put("type", o.isDelivery() ? "MCFB delivery" : "Partner pickup");
            m.put("partnerId", o.partnerId()); m.put("zip", p == null ? "" : p.zip()); m.put("town", p == null ? "" : p.town());
            m.put("orderNo", o.orderNo()); m.put("status", o.status()); m.put("source", "export: p3_orders");
            rows.add(m);
        }
        rows.sort(Comparator.comparing((Map<String, Object> m) -> (String) m.get("date")).thenComparing(m -> (String) m.get("zip")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scheduledTrips", rows);
        out.put("staffInputs", transport.get());
        out.put("historicalStorePickups", ds.historicalStorePickupsByPartner());
        out.put("syntheticTruckRuns", syn == null ? List.of() : syn.trucks().stream()
                .filter(t -> t.date != null && t.date.compareTo(from.toString()) >= 0 && t.date.compareTo(from.plusDays(days - 1).toString()) <= 0).toList());
        out.put("demo", syn != null);
        out.put("availability", List.of(
                Map.of("item", "Scheduled MCFB deliveries", "status", "Partial", "detail", "p3_orders requested_date + Delivery (portal orders, problem-3 sample). Truck, stop order and spare space are not recorded."),
                Map.of("item", "Partner pickup arrangements", "status", "Partial", "detail", "p3_orders Pickup rows; shared_partners gets_food_by"),
                Map.of("item", "Vehicle capacities", "status", "Missing", "detail", "Not in any export. Staff can enter spare pallets per truck run here."),
                Map.of("item", "Existing truck destinations", "status", "Partial", "detail", "Delivery orders name the partner; p3_delivery_sheets covers only Dec 7-11 and leaves truck/stop order blank."),
                Map.of("item", "Addresses / coordinates", "status", "Missing", "detail", "Only ZIP and town. No distances or road routes are calculated; ZIP/town grouping only."),
                Map.of("item", "MCFB warehouse location", "status", "Missing", "detail", "Not in the repository; no map is drawn."),
                Map.of("item", "Historical pickup patterns", "status", "Available", "detail", "p1_store_pickups_week: partners that collected from stores Nov 30-Dec 5. Evidence only, never a confirmed future trip.")));
        return out;
    }

    public Map<String, Object> dataQuality(LocalDate date) {
        DataSet ds = data();
        List<PalletAnalysis> an = analyses(date, UrgencyConfig.defaults());
        List<Map<String, Object>> items = new ArrayList<>();
        long stale = ChronoUnit.DAYS.between(ds.snapshotDate(), date);
        add(items, "Snapshot freshness", stale > 0 ? "warning" : "ok",
                "Inventory export taken " + ds.snapshotDate() + " 6:30 AM (per data README); analysis date " + date
                        + (stale > 0 ? ": export is " + stale + " day(s) old. Re-export from Primarius before acting." : ": same day."),
                stale > 0 ? 1 : 0, List.of());
        List<String> noLabel = ds.pallets().stream().filter(p -> p.rawDateOnLabel().isBlank()).map(Pallet::palletId).toList();
        add(items, "Missing label dates", "info", "Pallets with blank date_on_label; days-left comes from a category estimate or is unknown.", noLabel.size(), noLabel);
        List<String> cat = an.stream().filter(a -> a.evidenceType().equals("CATEGORY_ESTIMATE")).map(a -> a.pallet().palletId()).toList();
        add(items, "Category-based shelf-life estimates", "warning", "Illustrative estimates (est_basis = category shelf life), not validated food-safety rules.", cat.size(), cat);
        List<String> none = an.stream().filter(a -> a.evidenceType().equals("NONE")).map(a -> a.pallet().palletId()).toList();
        add(items, "No date and no estimate", none.isEmpty() ? "ok" : "warning", "est_basis n/a and no label: tier UNKNOWN, needs staff.", none.size(), none);
        List<String> invalid = an.stream().filter(PalletAnalysis::invalidQuantities).map(a -> a.pallet().palletId()).toList();
        add(items, "Invalid quantities", invalid.isEmpty() ? "ok" : "error", "Blank/negative cases or lbs, or open orders above cases on hand.", invalid.size(), invalid);
        List<String> dupP = dupes(ds.pallets().stream().map(Pallet::palletId).toList());
        add(items, "Duplicate pallet IDs", dupP.isEmpty() ? "ok" : "error", "Each pallet_id should appear once.", dupP.size(), dupP);
        List<String> dupPart = dupes(ds.partners().stream().map(Partner::partnerId).toList());
        add(items, "Duplicate partner IDs", dupPart.isEmpty() ? "ok" : "error", "Each partner_id should appear once.", dupPart.size(), dupPart);
        Set<String> pids = ds.partnersById().keySet();
        List<String> unmatchedCal = ds.events().stream().map(DistributionEvent::partnerId).filter(id -> !pids.contains(id)).distinct().toList();
        add(items, "Calendar partner IDs not in partner list", unmatchedCal.isEmpty() ? "ok" : "error", "Distribution events whose partner_id is unknown.", unmatchedCal.size(), unmatchedCal);
        List<String> unmatchedOrd = ds.orders().stream().map(ScheduledOrder::partnerId).filter(id -> !pids.contains(id)).distinct().toList();
        add(items, "Order partner IDs not in partner list", unmatchedOrd.isEmpty() ? "ok" : "warning", "p3_orders rows whose partner_id is unknown.", unmatchedOrd.size(), unmatchedOrd);
        Set<String> inCal = ds.events().stream().map(DistributionEvent::partnerId).collect(Collectors.toSet());
        List<String> notInCal = ds.partners().stream().filter(p -> !inCal.contains(p.partnerId())).map(p -> p.partnerId() + " (" + p.distributionDays() + ")").toList();
        add(items, "Partners with no calendar entries", notInCal.isEmpty() ? "ok" : "info", "Matched only as CONDITIONAL daily programs where the partner list says so.", notInCal.size(), notInCal);
        List<String> sameDay = ds.partners().stream().filter(p -> p.canTakeSameDayOffer() == null || p.canTakeSameDayOffer().isBlank()).map(Partner::partnerId).toList();
        add(items, "Unknown same-day offer willingness", "warning", "Blank can_take_same_day_offer: matches are CONDITIONAL until staff call.", sameDay.size(), sameDay);
        List<String> capMissing = ds.partners().stream().filter(p -> p.coldStoragePallets() == null || p.dryStoragePallets() == null).map(Partner::partnerId).toList();
        add(items, "Missing capacity information", capMissing.isEmpty() ? "ok" : "warning", "Blank cold/dry storage pallets.", capMissing.size(), capMissing);
        List<String> coolerZero = ds.partners().stream().filter(p -> Boolean.TRUE.equals(p.hasCooler()) && p.coldStoragePallets() != null && p.coldStoragePallets() == 0).map(Partner::partnerId).toList();
        add(items, "Cooler 'yes' but 0 cold pallets", coolerZero.isEmpty() ? "ok" : "warning", "Contradictory storage fields; treated as no cold capacity.", coolerZero.size(), coolerZero);
        add(items, "Transportation information", "info", "Partner list only says delivery vs dock pickup. Truck routes/capacity are not in the exports; "
                + "scheduled trips are inferred from p3_orders requested dates (" + ds.orders().size() + " orders).", 0, List.of());
        List<String> sorted = ds.pallets().stream().filter(Pallet::isSorted).map(p -> p.palletId() + " donated " + p.donationDateOnRecord() + ", received/sorted " + p.receivedDate()).toList();
        add(items, "Sorting-related date inconsistencies", "warning", "Sorted boxes keep the donation date but get a new received date; received-date FIFO would treat them as fresher.", sorted.size(), sorted);
        List<String> mism = an.stream().filter(a -> a.flags().stream().anyMatch(f -> f.contains("disagrees"))).map(a -> a.pallet().palletId()).toList();
        add(items, "Estimate vs label disagreements", mism.isEmpty() ? "ok" : "warning", "est_days_left does not match the label date at the snapshot.", mism.size(), mism);
        List<String> loc = an.stream().filter(a -> a.flags().stream().anyMatch(f -> f.contains("non-cooler") || f.contains("non-freezer") || f.contains("dock"))).map(a -> a.pallet().palletId() + " @ " + a.pallet().location()).toList();
        add(items, "Location / storage notes", loc.isEmpty() ? "ok" : "info", "Cold items outside cooler/freezer racks or still on the dock.", loc.size(), loc);
        if (!ds.mappedCategories().isEmpty()) {
            List<String> unmapped = ds.pallets().stream().map(Pallet::category).distinct().filter(c -> !ds.mappedCategories().contains(c)).toList();
            add(items, "Inventory categories missing from the illustrative category map", unmapped.isEmpty() ? "ok" : "info",
                    "Informational only (Meal Connect entry is out of scope).", unmapped.size(), unmapped);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("source", ds.sourceDescription());
        out.put("snapshotDate", ds.snapshotDate().toString());
        out.put("rowCounts", ds.rowCounts());
        out.put("loadIssues", ds.loadIssues());
        out.put("items", items);
        return out;
    }

    private static List<String> dupes(List<String> ids) {
        Set<String> seen = new HashSet<>();
        return ids.stream().filter(i -> !seen.add(i)).distinct().toList();
    }

    private static void add(List<Map<String, Object>> items, String check, String level, String detail, int count, List<String> examples) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("check", check); m.put("level", level); m.put("detail", detail); m.put("count", count);
        m.put("examples", examples.size() > 40 ? examples.subList(0, 40) : examples);
        items.add(m);
    }
}
