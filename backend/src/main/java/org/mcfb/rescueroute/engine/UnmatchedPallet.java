package org.mcfb.rescueroute.engine;

import java.util.List;

/** Urgent stock the plan did not place, with the cause and suggested (unconfirmed) escalation pathways. */
public record UnmatchedPallet(String palletId, String itemDescription, String category, String storage, String tier,
                              Integer daysLeft, int unallocatedCases, Double unallocatedLbs, String cause, String reason,
                              List<String> escalation) {
}
