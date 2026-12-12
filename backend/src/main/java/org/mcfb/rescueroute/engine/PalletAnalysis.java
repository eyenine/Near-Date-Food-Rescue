package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.model.Pallet;

import java.time.LocalDate;
import java.util.List;

/**
 * Explainable result of the morning priority engine for one pallet.
 * evidenceType: LABEL (recorded date, measured), CATEGORY_ESTIMATE (illustrative estimate), NONE.
 */
public record PalletAnalysis(
        Pallet pallet,
        int exportAvailableCases,          // max(0, on hand - open orders): from the export
        int locallyReservedCases,          // held by active offers in this tool (local only)
        int availableCases,                // export available minus local reservations
        Double availableLbsEstimate,       // lbs x availableCases / casesOnHand (ESTIMATE)
        Integer daysLeft,                  // relative to the analysis date
        String evidenceType,
        String evidenceText,
        String confidence,
        Tier tier,
        int rank,
        LocalDate lastUsefulDate,
        List<String> flags,
        List<String> verification,
        String nextAction,
        String explanation,
        boolean invalidQuantities) {
}
