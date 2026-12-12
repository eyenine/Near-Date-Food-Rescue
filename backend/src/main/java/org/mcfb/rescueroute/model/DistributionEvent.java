package org.mcfb.rescueroute.model;

import java.time.LocalDate;

/** One row of shared_distribution_calendar.csv. */
public record DistributionEvent(LocalDate date, String weekday, String partnerId, String distributionType, String zip,
                                String startTime, String foodDropTime, Integer expectedHouseholds,
                                Integer palletsPlanned, boolean cancelled, String cancelReason) {
}
