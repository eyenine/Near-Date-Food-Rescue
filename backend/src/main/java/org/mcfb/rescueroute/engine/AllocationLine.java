package org.mcfb.rescueroute.engine;

import java.time.LocalDate;
import java.util.List;

/**
 * Decision x(i,j,k): cases of pallet i to partner j through transport option k.
 * status PROPOSED (recorded data complete) or CONDITIONAL (something must be verified first). Neither is approved.
 */
public record AllocationLine(String palletId, String itemDescription, String category, String storage, String location,
                             String tier, Integer daysLeft, String partnerId, String partnerLabel, String partnerZip, String partnerTown,
                             int cases, Double estLbs, LocalDate distributionDate, String distributionType,
                             String transportClass, String transportLabel, String transportSource, String transportEvidence,
                             LocalDate tripDate, String truckId, double score, String status, String rationale,
                             List<String> conditions, List<String> staffChecks, int partnerRankForPallet) {
}
