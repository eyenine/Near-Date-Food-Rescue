package org.mcfb.rescueroute.transport;

import java.util.*;

/**
 * SYNTHETIC demo data (see /synthetic-data/README.md): invented truck routes with capacity, partner food
 * preferences and approximate ZIP centroids. Used only when the demo switch is on and labelled wherever it is used.
 */
public record SyntheticData(List<TruckRun> trucks, Map<String, Preference> preferences, Map<String, double[]> zipLocations,
                            double[] warehouse, String source) {

    public record Preference(Set<String> doesNotAccept, Set<String> prefers, Integer maxSameDayCases) {}

    public double[] loc(String zip) { return zip == null ? null : zipLocations.get(zip); }

    /** Straight-line (haversine) km between two ZIP centroids; null when either is unknown. Not a road distance. */
    public Double km(String zipA, String zipB) {
        double[] a = loc(zipA), b = loc(zipB);
        return a == null || b == null ? null : haversine(a, b);
    }

    public Double kmFromWarehouse(String zip) {
        double[] a = loc(zip);
        return a == null || warehouse == null ? null : haversine(warehouse, a);
    }

    public static double haversine(double[] a, double[] b) {
        double r = 6371, dLat = Math.toRadians(b[0] - a[0]), dLon = Math.toRadians(b[1] - a[1]);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(a[0])) * Math.cos(Math.toRadians(b[0])) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.sqrt(h));
    }
}
