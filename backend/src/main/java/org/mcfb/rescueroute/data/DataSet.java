package org.mcfb.rescueroute.data;

import org.mcfb.rescueroute.model.*;

import java.time.LocalDate;
import java.util.*;

/** Immutable snapshot of all loaded exports plus load-time issues. */
public record DataSet(List<Pallet> pallets, List<Partner> partners, List<DistributionEvent> events,
                      List<ScheduledOrder> orders, LocalDate snapshotDate, String sourceDescription,
                      List<String> loadIssues, Map<String, Integer> rowCounts,
                      Set<String> mappedCategories,
                      Map<String, Integer> historicalStorePickupsByPartner, int storeCount) {

    public Map<String, Partner> partnersById() {
        Map<String, Partner> m = new LinkedHashMap<>();
        for (Partner p : partners) m.put(p.partnerId(), p);
        return m;
    }
}
