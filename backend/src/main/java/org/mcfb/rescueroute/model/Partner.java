package org.mcfb.rescueroute.model;

/** One row of shared_partners.csv. Capacities are null when blank/invalid (never defaulted). */
public record Partner(
        String partnerId, String label, String type, String zip, String town, String ordersPlacedBy,
        String getsFoodBy, String usualOrderDays, String distributionDays, Integer familiesPerWeek,
        Boolean hasCooler, Boolean hasFreezer, Double coldStoragePallets, Double dryStoragePallets,
        String canTakeSameDayOffer) {

    public boolean isDelivery() { return getsFoodBy != null && getsFoodBy.toLowerCase().startsWith("deliver"); }

    /** Daily in-house meal programs are not in the distribution calendar. */
    public boolean isDailyProgram() { return distributionDays != null && distributionDays.toLowerCase().startsWith("daily"); }
}
