package org.mcfb.rescueroute.api;

import org.mcfb.rescueroute.RescueService;
import org.mcfb.rescueroute.assistant.RuleAssistant;
import org.mcfb.rescueroute.data.DataSet;
import org.mcfb.rescueroute.engine.*;
import org.mcfb.rescueroute.offers.*;
import org.mcfb.rescueroute.report.WarehouseReport;
import org.mcfb.rescueroute.transport.PickupConfirmation;
import org.mcfb.rescueroute.transport.TruckRun;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** REST API for the React UI. Read-only over the exports; writes only the local state JSON files. */
@RestController
@RequestMapping("/api")
public class ApiController {

    private final RescueService svc;

    public ApiController(RescueService svc) { this.svc = svc; }

    /** Common query parameters shared by most endpoints. */
    public record Q(String date, Integer criticalMax, Integer highMax, Integer elevatedMax, Integer window,
                    Double wTiming, Double wTransport, Double wCapacity, Double wProximity,
                    Integer maxPallets, Integer maxPartners, String strategy, Boolean demo) {}

    /** SYNTHETIC demo data when the UI switch is on, else null (real exports only). */
    private org.mcfb.rescueroute.transport.SyntheticData syn(Q q) { return Boolean.TRUE.equals(q.demo()) ? svc.synthetic() : null; }

    private LocalDate date(Q q) {
        return q.date() == null || q.date().isBlank() ? svc.data().snapshotDate() : LocalDate.parse(q.date());
    }

    private UrgencyConfig cfg(Q q) {
        UrgencyConfig d = UrgencyConfig.defaults();
        return new UrgencyConfig(q.criticalMax() == null ? d.criticalMax() : q.criticalMax(),
                q.highMax() == null ? d.highMax() : q.highMax(), q.elevatedMax() == null ? d.elevatedMax() : q.elevatedMax());
    }

    private MatchWeights weights(Q q) {
        MatchWeights d = MatchWeights.defaults();
        return new MatchWeights(q.wTiming() == null ? d.timing() : q.wTiming(), q.wTransport() == null ? d.transport() : q.wTransport(),
                q.wCapacity() == null ? d.capacity() : q.wCapacity(), q.wProximity() == null ? d.proximity() : q.wProximity());
    }

    private int window(Q q) { return q.window() == null ? 2 : q.window(); }

    private AllocationResult plan(Q q) {
        AllocationEngine.Strategy s = q.strategy() == null || q.strategy().isBlank() ? AllocationEngine.Strategy.JOINT
                : AllocationEngine.Strategy.valueOf(q.strategy());
        return svc.plan(date(q), cfg(q), new AllocationEngine.Params(s, q.maxPallets() == null ? 0 : q.maxPallets(),
                q.maxPartners() == null ? 2 : q.maxPartners(), window(q), weights(q), svc.transport().get(), syn(q)));
    }

    @GetMapping("/meta")
    public Map<String, Object> meta(Q q) {
        DataSet ds = svc.data();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("product", "Nourish AI");
        m.put("snapshotDate", ds.snapshotDate().toString());
        m.put("snapshotNote", "Primarius inventory export, 6:30 AM Fri Dec 11 2026 (per data/README). Static export, not live.");
        m.put("analysisDate", date(q).toString());
        m.put("staleDays", java.time.temporal.ChronoUnit.DAYS.between(ds.snapshotDate(), date(q)));
        m.put("source", ds.sourceDescription());
        m.put("rowCounts", ds.rowCounts());
        m.put("storeCount", ds.storeCount());
        m.put("loadIssues", ds.loadIssues());
        m.put("calendarRange", ds.events().stream().map(e -> e.date()).min(Comparator.naturalOrder()).map(Object::toString).orElse("") + " to "
                + ds.events().stream().map(e -> e.date()).max(Comparator.naturalOrder()).map(Object::toString).orElse(""));
        m.put("defaults", Map.of("weights", MatchWeights.defaults(), "urgency", UrgencyConfig.defaults(), "window", 2, "maxPartners", 2));
        m.put("filters", Map.of(
                "categories", ds.pallets().stream().map(p -> p.category()).distinct().sorted().toList(),
                "storage", ds.pallets().stream().map(p -> p.storage()).distinct().sorted().toList(),
                "sources", ds.pallets().stream().map(p -> p.source()).distinct().sorted().toList(),
                "zones", ds.pallets().stream().map(p -> p.location().startsWith("DOCK") ? "DOCK" : p.location().substring(0, 1)).distinct().sorted().toList()));
        m.put("partners", ds.partners().stream().map(p -> Map.of("id", p.partnerId(), "label", p.label(), "zip", p.zip(), "town", p.town(), "type", p.type())).toList());
        return m;
    }

    @GetMapping("/pallets")
    public List<PalletAnalysis> pallets(Q q) { return svc.analyses(date(q), cfg(q)); }

    @GetMapping("/pallets/{id}/matches")
    public Map<String, Object> matches(@PathVariable String id, Q q, @RequestParam(required = false) String exclude) {
        Set<String> ex = exclude == null || exclude.isBlank() ? Set.of() : Arrays.stream(exclude.split(",")).map(String::trim).collect(Collectors.toSet());
        Set<String> declined = svc.offers().list().stream().filter(o -> o.palletId.equals(id) && o.status == OfferStatus.DECLINED)
                .map(o -> o.partnerId).collect(Collectors.toSet());
        Set<String> all = new HashSet<>(ex); all.addAll(declined);
        List<PartnerMatch> ms = svc.matches(id, date(q), cfg(q), window(q), weights(q), all, syn(q));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pallet", svc.analysis(id, date(q), cfg(q)));
        out.put("windowEnd", MatchingEngine.windowEnd(svc.analysis(id, date(q), cfg(q)), new MatchContext(date(q), window(q), null, null, null, true)));
        out.put("declinedPartners", declined);
        out.put("matches", ms);
        out.put("usableCount", ms.stream().filter(PartnerMatch::usable).count());
        Map<String, Long> reasons = ms.stream().filter(m -> !m.usable()).collect(Collectors.groupingBy(
                m -> m.exclusionReasons().isEmpty() ? "other" : AllocationEngineCause.of(m.exclusionReasons().get(0)), LinkedHashMap::new, Collectors.counting()));
        out.put("exclusionSummary", reasons);
        return out;
    }

    @GetMapping("/plan")
    public AllocationResult plan(Q q, @RequestParam(required = false) String dummy) { return plan(q); }

    @GetMapping("/compare")
    public Map<String, Object> compare(Q q) {
        return svc.compare(date(q), cfg(q), q.maxPallets() == null ? 0 : q.maxPallets(), q.maxPartners() == null ? 2 : q.maxPartners(), window(q), weights(q), syn(q));
    }

    @GetMapping("/calendar/activity")
    public List<Map<String, Object>> activity(Q q, @RequestParam(defaultValue = "7") int days) { return svc.activity(date(q), days); }

    @GetMapping("/data-quality")
    public Map<String, Object> dataQuality(Q q) { return svc.dataQuality(date(q)); }

    @PostMapping("/reload")
    public Map<String, Object> reload() {
        svc.repo().reload();
        return Map.of("ok", svc.repo().loadError() == null, "error", Objects.toString(svc.repo().loadError(), ""));
    }

    // ---------- transportation ----------
    @GetMapping("/transport")
    public Map<String, Object> transport(Q q, @RequestParam(defaultValue = "7") int days) { return svc.transportOverview(date(q), days, syn(q)); }

    /** Locations for the schematic map: SYNTHETIC approximate ZIP centroids and the assumed warehouse point. */
    @GetMapping("/geo")
    public Map<String, Object> geo() {
        var sd = svc.synthetic();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", "SYNTHETIC approximate ZIP centroids and an assumed warehouse point. Straight lines are schematic, not roads.");
        m.put("warehouse", sd.warehouse());
        m.put("zips", sd.zipLocations());
        m.put("syntheticTrucks", sd.trucks());
        m.put("source", sd.source());
        return m;
    }

    @PostMapping("/transport/trucks")
    public TruckRun addTruck(@RequestBody TruckRun t) {
        Set<String> ids = svc.data().partnersById().keySet();
        for (String s : t.stopPartnerIds) if (!ids.contains(s.trim())) throw new IllegalArgumentException("Unknown partner ID " + s);
        return svc.transport().addTruck(t);
    }

    @PostMapping("/transport/pickups")
    public PickupConfirmation addPickup(@RequestBody PickupConfirmation p) {
        if (!svc.data().partnersById().containsKey(p.partnerId)) throw new IllegalArgumentException("Unknown partner ID " + p.partnerId);
        return svc.transport().addPickup(p);
    }

    @DeleteMapping("/transport/{id}")
    public Map<String, Object> removeTransport(@PathVariable String id) { svc.transport().remove(id); return Map.of("ok", true); }

    @PostMapping("/transport/reset")
    public Map<String, Object> resetTransport() { svc.transport().reset(); return Map.of("ok", true); }

    // ---------- offers ----------
    @GetMapping("/offers")
    public Map<String, Object> offers() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("offers", svc.offers().list());
        m.put("checks", OfferService.CHECKS);
        m.put("statuses", Arrays.stream(OfferStatus.values()).map(s -> Map.of("id", s.name(), "label", s.label,
                "next", s.next().stream().map(Enum::name).toList())).toList());
        m.put("templates", svc.offers().templates());
        return m;
    }

    @PostMapping("/offers")
    public Offer createOffer(@RequestBody Offer o) { return svc.offers().create(o); }

    @PutMapping("/offers/{id}")
    public Offer updateOffer(@PathVariable String id, @RequestBody Offer o) { return svc.offers().update(id, o); }

    @PostMapping("/offers/{id}/status")
    public Offer status(@PathVariable String id, @RequestBody Map<String, String> body) {
        return svc.offers().transition(id, OfferStatus.valueOf(body.get("status")), body.get("note"));
    }

    @PostMapping("/offers/{id}/regenerate")
    public Offer regenerate(@PathVariable String id) { return svc.offers().regenerateMessage(id); }

    @GetMapping("/offers/audit")
    public List<AuditEntry> audit() { return svc.offers().audit(); }

    @PutMapping("/offers/templates")
    public Map<String, String> templates(@RequestBody Map<String, String> t) {
        svc.offers().setTemplates(t.get("subject"), t.get("body"));
        return svc.offers().templates();
    }

    @PostMapping("/offers/reset")
    public Map<String, Object> resetOffers() { svc.offers().reset(); return Map.of("ok", true); }

    // ---------- reports ----------
    private List<WarehouseReport.Row> reportRows(Q q) {
        return WarehouseReport.rows(date(q), svc.analyses(date(q), cfg(q)), plan(q), svc.offers().list());
    }

    @GetMapping(value = "/reports/warehouse.html", produces = MediaType.TEXT_HTML_VALUE)
    public String warehouseHtml(Q q) { return WarehouseReport.html(reportRows(q), date(q), svc.data().snapshotDate()); }

    @GetMapping("/reports/warehouse.json")
    public List<WarehouseReport.Row> warehouseJson(Q q) { return reportRows(q); }

    @GetMapping("/reports/warehouse.csv")
    public ResponseEntity<String> warehouseCsv(Q q) {
        return csv("warehouse-action-sheet-" + date(q) + ".csv", WarehouseReport.csv(reportRows(q), date(q), svc.data().snapshotDate()));
    }

    @GetMapping("/reports/plan.csv")
    public ResponseEntity<String> planCsv(Q q) {
        AllocationResult r = plan(q);
        StringBuilder sb = new StringBuilder("pallet_id,item,category,storage,location,urgency,days_left,partner_id,partner,zip,cases,est_lbs,distribution_date,transport_class,transport_source,trip_date,truck_id,score,status,conditions\n");
        for (AllocationLine l : r.lines())
            sb.append(String.join(",", List.of(l.palletId(), qc(l.itemDescription()), qc(l.category()), l.storage(), l.location(), l.tier(),
                    String.valueOf(l.daysLeft()), l.partnerId(), qc(l.partnerLabel()), l.partnerZip(), String.valueOf(l.cases()),
                    String.valueOf(Math.round(l.estLbs())), String.valueOf(l.distributionDate()), l.transportLabel(), qc(l.transportSource()),
                    String.valueOf(l.tripDate()), Objects.toString(l.truckId(), ""), String.valueOf(l.score()), l.status(), qc(String.join("; ", l.conditions()))))).append('\n');
        return csv("allocation-plan-" + date(q) + ".csv", sb.toString());
    }

    @GetMapping("/reports/priority.csv")
    public ResponseEntity<String> priorityCsv(Q q) {
        StringBuilder sb = new StringBuilder("rank,pallet_id,item,category,storage,location,source,donation_date,received_date,sorted_on,label_date,days_left,evidence,confidence,urgency,cases_on_hand,open_orders,local_reserved,available_cases,est_available_lbs,next_action,flags\n");
        for (PalletAnalysis a : svc.analyses(date(q), cfg(q))) {
            var p = a.pallet();
            sb.append(String.join(",", List.of(String.valueOf(a.rank()), p.palletId(), qc(p.itemDescription()), qc(p.category()), p.storage(), p.location(),
                    qc(p.source()), String.valueOf(p.donationDateOnRecord()), String.valueOf(p.receivedDate()), Objects.toString(p.sortedOn(), ""),
                    Objects.toString(p.dateOnLabel(), ""), Objects.toString(a.daysLeft(), ""), a.evidenceType(), qc(a.confidence()), a.tier().label,
                    Objects.toString(p.casesOnHand(), ""), Objects.toString(p.casesOnOpenOrders(), ""), String.valueOf(a.locallyReservedCases()),
                    String.valueOf(a.availableCases()), a.availableLbsEstimate() == null ? "" : String.valueOf(Math.round(a.availableLbsEstimate())),
                    qc(a.nextAction()), qc(String.join("; ", a.flags()))))).append('\n');
        }
        return csv("morning-priority-" + date(q) + ".csv", sb.toString());
    }

    @GetMapping("/assistant")
    public Map<String, Object> assistant(Q q, @RequestParam(required = false, defaultValue = "") String question) {
        LocalDate d = date(q);
        return RuleAssistant.answer(question, svc.analyses(d, cfg(q)), plan(q), svc.offers().list(),
                pid -> svc.matches(pid, d, cfg(q), window(q), weights(q), Set.of(), syn(q)));
    }

    private static ResponseEntity<String> csv(String name, String body) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(new MediaType("text", "csv")).body(body);
    }

    private static String qc(String s) { return s == null ? "" : "\"" + s.replace("\"", "\"\"") + "\""; }

    /** Small adapter so the controller can reuse the cause labels. */
    static final class AllocationEngineCause {
        static String of(String r) {
            if (r.startsWith("No distribution")) return "No distribution in the window";
            if (r.contains("cooler") || r.contains("freezer") || r.contains("cold storage")) return "No suitable cold storage";
            if (r.contains("already used") || r.contains("less than one case")) return "Capacity already used";
            if (r.contains("unplanned")) return "Cannot take unplanned loads";
            if (r.contains("staff review") || r.contains("no usable date")) return "Pallet needs staff review";
            if (r.contains("Excluded by staff")) return "Excluded by staff / declined";
            if (r.contains("No uncommitted")) return "No uncommitted cases";
            return r;
        }
    }
}
