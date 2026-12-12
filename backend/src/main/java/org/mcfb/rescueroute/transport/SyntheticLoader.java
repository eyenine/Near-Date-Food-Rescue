package org.mcfb.rescueroute.transport;

import org.mcfb.rescueroute.data.CsvTable;
import org.springframework.core.io.ClassPathResource;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Loads the SYNTHETIC demo files from a folder (default ../synthetic-data) or the bundled classpath copy. */
public final class SyntheticLoader {
    private SyntheticLoader() {}

    public static SyntheticData load(String dir) {
        Path d = dir == null ? null : Paths.get(dir).toAbsolutePath().normalize();
        boolean useDir = d != null && Files.isRegularFile(d.resolve("synthetic_truck_runs.csv"));
        String src = useDir ? d.toString() : "bundled copy (classpath:synthetic-data/)";
        try {
            CsvTable trucks = read(useDir ? d : null, "synthetic_truck_runs.csv");
            CsvTable prefs = read(useDir ? d : null, "synthetic_partner_preferences.csv");
            CsvTable zips = read(useDir ? d : null, "synthetic_zip_locations.csv");
            List<TruckRun> runs = new ArrayList<>();
            if (trucks != null) for (Map<String, String> r : trucks.rows()) {
                TruckRun t = new TruckRun();
                t.id = r.get("truck_run_id"); t.date = r.get("date"); t.departureTime = r.get("departure_time");
                t.stopPartnerIds = Arrays.stream(r.get("stops").split("\\s+")).filter(s -> !s.isBlank()).toList();
                t.spareCapacityPallets = Double.parseDouble(r.get("spare_pallets"));
                t.refrigerated = "yes".equalsIgnoreCase(r.get("refrigerated"));
                t.notes = "SYNTHETIC " + r.get("vehicle") + ", capacity " + r.get("capacity_pallets") + " pallets, planned load " + r.get("planned_load_pallets");
                t.synthetic = true;
                runs.add(t);
            }
            Map<String, SyntheticData.Preference> pm = new HashMap<>();
            if (prefs != null) for (Map<String, String> r : prefs.rows())
                pm.put(r.get("partner_id"), new SyntheticData.Preference(split(r.get("does_not_accept")), split(r.get("prefers")),
                        r.get("max_same_day_cases").isBlank() ? null : Integer.parseInt(r.get("max_same_day_cases"))));
            Map<String, double[]> zl = new HashMap<>();
            double[] wh = null;
            if (zips != null) for (Map<String, String> r : zips.rows()) {
                double[] ll = {Double.parseDouble(r.get("lat")), Double.parseDouble(r.get("lon"))};
                if ("warehouse_assumed".equals(r.get("kind"))) wh = ll; else zl.put(r.get("zip"), ll);
            }
            return new SyntheticData(runs, pm, zl, wh, src);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Could not load synthetic demo data: " + e.getMessage());
        }
    }

    private static Set<String> split(String s) {
        Set<String> out = new LinkedHashSet<>();
        if (s != null) for (String x : s.split(";")) if (!x.isBlank()) out.add(x.trim());
        return out;
    }

    private static CsvTable read(Path dir, String name) throws IOException {
        if (dir != null) {
            Path p = dir.resolve(name);
            return Files.isRegularFile(p) ? CsvTable.parse(name, Files.newBufferedReader(p, StandardCharsets.UTF_8)) : null;
        }
        ClassPathResource r = new ClassPathResource("synthetic-data/" + name);
        return r.exists() ? CsvTable.parse(name, new InputStreamReader(r.getInputStream(), StandardCharsets.UTF_8)) : null;
    }
}
