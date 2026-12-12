package org.mcfb.rescueroute.engine;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * A partner evaluated for one pallet. status: ELIGIBLE (all checks pass on recorded data), CONDITIONAL (passes the
 * mandatory checks but something must be verified), EXCLUDED (a mandatory check failed; score forced to 0).
 * score is a decision-support heuristic out of 100, not a probability of successful distribution.
 */
public record PartnerMatch(
        String partnerId, String partnerLabel, String partnerType, String town, String zip, String status,
        LocalDate nextDistributionDate, String distributionType, String startTime, Integer expectedHouseholds,
        Integer daysUntilDistribution, String storageEvidence, String capacityEvidence,
        String transportClass, String transportLabel, String transportSource, String transportEvidence,
        LocalDate tripDate, String truckId, String geographicEvidence,
        Double capacityPallets, Double remainingCapacityPallets, int recommendedCases, Double recommendedLbs,
        double score, Map<String, Double> scoreBreakdown, Map<String, Double> weightsUsed,
        String explanation, List<String> missingInfo, List<String> conditions, List<String> exclusionReasons,
        List<String> verification) {

    public boolean usable() { return !"EXCLUDED".equals(status); }
}
