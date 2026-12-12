package org.mcfb.rescueroute.engine;

import java.util.List;
import java.util.Map;

public record AllocationResult(String strategy, String strategyDescription, List<AllocationLine> lines,
                               List<UnmatchedPallet> unmatched, List<String> processingOrder,
                               Map<String, Object> metrics, Map<String, Object> parameters) {
}
