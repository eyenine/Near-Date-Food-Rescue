package org.mcfb.rescueroute.data;

import org.mcfb.rescueroute.config.RescueRouteProperties;
import org.mcfb.rescueroute.model.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Loads the static CSV exports READ-ONLY. Source files are never modified.
 * Looks in the configured data directory first, then in the bundled read-only copy (classpath sample-data/).
 */
@Component
public class DataLoader {

    public static final String INVENTORY = "p1_inventory_on_hand.csv";
    public static final String PARTNERS = "shared_partners.csv";
    public static final String CALENDAR = "shared_distribution_calendar.csv";
    public static final String ORDERS = "p3_orders.csv";
    public static final String STORE_PICKUPS = "p1_store_pickups_week.csv";
    public static final String CATEGORY_MAP = "p1_category_map_ILLUSTRATIVE.csv";

    private final RescueRouteProperties props;

    public DataLoader(RescueRouteProperties props) { this.props = props; }

    public DataSet load() {
        Path dir = props.dataDir() == null ? null : Paths.get(props.dataDir()).toAbsolutePath().normalize();
        boolean useDir = dir != null && Files.isRegularFile(dir.resolve(INVENTORY));
        String sourceDesc = useDir ? dir.toString() : "bundled read-only copy (classpath:sample-data/)";
        LocalDate snapshot = LocalDate.parse(props.snapshotDate() == null ? "2026-12-11" : props.snapshotDate());
        return load(name -> open(useDir ? dir : null, name), snapshot, sourceDesc);
    }

    /** Testable entry point: opener returns a Reader for a file name, or null if the file is absent. */
    public static DataSet load(Opener opener, LocalDate snapshot, String sourceDesc) {
        List<String> issues = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();

        CsvTable inv = read(opener, INVENTORY, true);
        inv.requireColumns("pallet_id", "item_code", "item_description", "category", "storage", "source",
                "received_date", "donation_date_on_record", "sorted_on", "date_on_label", "est_days_left",
                "est_basis", "cases_on_hand", "lbs", "location", "posted_to_portal", "cases_on_open_orders");
        if (inv.rows().isEmpty()) throw new DataLoadException(INVENTORY + " has a header but no pallet rows.");
        CsvTable par = read(opener, PARTNERS, true);
        par.requireColumns("partner_id", "label", "type", "gets_food_by", "distribution_days", "has_cooler",
                "has_freezer", "cold_storage_pallets", "dry_storage_pallets", "can_take_same_day_offer");
        CsvTable cal = read(opener, CALENDAR, true);
        cal.requireColumns("date", "partner_id", "distribution_type", "start_time", "cancelled");
        CsvTable ord = read(opener, ORDERS, false);
        if (ord == null) issues.add(ORDERS + " not found: 'truck already scheduled' transport evidence is unavailable.");
        else ord.requireColumns("order_no", "partner_id", "requested_date", "delivery_or_pickup", "status");

        List<Pallet> pallets = new ArrayList<>();
        for (Map<String, String> r : inv.rows()) {
            pallets.add(new Pallet(r.get("pallet_id"), r.get("item_code"), r.get("item_description"), r.get("category"),
                    r.get("storage"), r.get("source"), date(r.get("received_date")), date(r.get("donation_date_on_record")),
                    date(r.get("sorted_on")), date(r.get("date_on_label")), integer(r.get("est_days_left")), r.get("est_basis"),
                    integer(r.get("cases_on_hand")), dbl(r.get("lbs")), r.get("location"),
                    "yes".equalsIgnoreCase(r.get("posted_to_portal")), integer(r.get("cases_on_open_orders")),
                    r.get("date_on_label"), r.get("est_days_left"), r.get("cases_on_hand"), r.get("lbs"),
                    r.get("cases_on_open_orders")));
        }
        List<Partner> partners = new ArrayList<>();
        for (Map<String, String> r : par.rows()) {
            partners.add(new Partner(r.get("partner_id"), r.get("label"), r.get("type"), r.getOrDefault("zip", ""),
                    r.getOrDefault("town", ""), r.getOrDefault("orders_placed_by", ""), r.get("gets_food_by"),
                    r.getOrDefault("usual_order_days", ""), r.get("distribution_days"), integer(r.getOrDefault("families_per_week", "")),
                    yesNo(r.get("has_cooler")), yesNo(r.get("has_freezer")), dbl(r.get("cold_storage_pallets")),
                    dbl(r.get("dry_storage_pallets")), r.get("can_take_same_day_offer")));
        }
        List<DistributionEvent> events = new ArrayList<>();
        for (Map<String, String> r : cal.rows()) {
            LocalDate d = date(r.get("date"));
            if (d == null) { issues.add(CALENDAR + ": unreadable date '" + r.get("date") + "' for " + r.get("partner_id") + " (row skipped)"); continue; }
            events.add(new DistributionEvent(d, r.getOrDefault("weekday", ""), r.get("partner_id"), r.get("distribution_type"),
                    r.getOrDefault("zip", ""), r.get("start_time"), r.getOrDefault("food_drop_time", ""),
                    integer(r.getOrDefault("expected_households", "")), integer(r.getOrDefault("pallets_planned", "")),
                    "yes".equalsIgnoreCase(r.get("cancelled")), r.getOrDefault("cancel_reason", "")));
        }
        List<ScheduledOrder> orders = new ArrayList<>();
        if (ord != null) for (Map<String, String> r : ord.rows()) {
            LocalDate d = date(r.get("requested_date"));
            if (d != null) orders.add(new ScheduledOrder(r.get("order_no"), r.get("partner_id"), d, r.get("delivery_or_pickup"), r.get("status")));
        }
        Set<String> mapped = new LinkedHashSet<>();
        CsvTable map = read(opener, CATEGORY_MAP, false);
        if (map != null && map.header().contains("category_as_entered"))
            for (Map<String, String> r : map.rows()) mapped.add(r.get("category_as_entered"));
        else issues.add(CATEGORY_MAP + " not found: category mapping check skipped.");
        // Historical store pickups (Nov 30 - Dec 5): evidence a partner has run pickups, NEVER a confirmed future trip.
        Map<String, Integer> histPickups = new LinkedHashMap<>();
        int storeCount = 0;
        CsvTable sp = read(opener, STORE_PICKUPS, false);
        if (sp == null) issues.add(STORE_PICKUPS + " not found: historical pickup evidence unavailable.");
        else {
            sp.requireColumns("store_id", "collected_by", "pounds");
            Set<String> stores = new HashSet<>();
            for (Map<String, String> r : sp.rows()) {
                stores.add(r.get("store_id"));
                String cb = r.get("collected_by");
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("P-\\d+").matcher(cb == null ? "" : cb);
                Double lb = dbl(r.get("pounds"));
                if (m.find() && lb != null && lb > 0) histPickups.merge(m.group(), 1, Integer::sum);
            }
            storeCount = stores.size();
            counts.put(STORE_PICKUPS, sp.rows().size());
        }
        counts.put(INVENTORY, pallets.size());
        counts.put(PARTNERS, partners.size());
        counts.put(CALENDAR, events.size());
        counts.put(ORDERS, orders.size());
        return new DataSet(List.copyOf(pallets), List.copyOf(partners), List.copyOf(events), List.copyOf(orders),
                snapshot, sourceDesc, issues, counts, mapped, histPickups, storeCount);
    }

    @FunctionalInterface
    public interface Opener { Reader open(String fileName) throws IOException; }

    private static CsvTable read(Opener opener, String name, boolean required) {
        try {
            Reader r = opener.open(name);
            if (r == null) {
                if (required) throw new DataLoadException("Required export " + name + " was not found in the data folder.");
                return null;
            }
            return CsvTable.parse(name, r);
        } catch (IOException e) {
            throw new DataLoadException("Could not read " + name + ": " + e.getMessage());
        }
    }

    private static Reader open(Path dir, String name) throws IOException {
        if (dir != null) {
            Path p = dir.resolve(name);
            return Files.isRegularFile(p) ? Files.newBufferedReader(p, StandardCharsets.UTF_8) : null;
        }
        ClassPathResource res = new ClassPathResource("sample-data/" + name);
        return res.exists() ? new InputStreamReader(res.getInputStream(), StandardCharsets.UTF_8) : null;
    }

    static LocalDate date(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s.trim()); } catch (DateTimeParseException e) { return null; }
    }

    static Integer integer(String s) {
        if (s == null || s.isBlank()) return null;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return null; }
    }

    static Double dbl(String s) {
        if (s == null || s.isBlank()) return null;
        try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return null; }
    }

    static Boolean yesNo(String s) {
        if (s == null || s.isBlank()) return null;
        if (s.trim().equalsIgnoreCase("yes")) return true;
        if (s.trim().equalsIgnoreCase("no")) return false;
        return null;
    }
}
