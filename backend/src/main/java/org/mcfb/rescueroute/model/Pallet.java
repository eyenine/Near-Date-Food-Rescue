package org.mcfb.rescueroute.model;

import java.time.LocalDate;

/**
 * One row of p1_inventory_on_hand.csv. Parsed numbers/dates are null when the source value is blank or invalid;
 * the raw string is kept so data-quality checks can report exactly what was in the export.
 */
public record Pallet(
        String palletId, String itemCode, String itemDescription, String category, String storage, String source,
        LocalDate receivedDate, LocalDate donationDateOnRecord, LocalDate sortedOn, LocalDate dateOnLabel,
        Integer estDaysLeft, String estBasis, Integer casesOnHand, Double lbs, String location,
        boolean postedToPortal, Integer casesOnOpenOrders,
        String rawDateOnLabel, String rawEstDaysLeft, String rawCasesOnHand, String rawLbs, String rawCasesOnOpenOrders) {

    public boolean isSorted() { return sortedOn != null; }
}
