package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.transport.SyntheticData;
import org.mcfb.rescueroute.transport.TransportInputs;

import java.time.LocalDate;
import java.util.*;

/**
 * Inputs and running state shared by matching and allocation.
 * usedPallets: pallet-equivalents assigned per partner/storage class in this plan ("P-001|COLD").
 * usedTruck: pallet-equivalents loaded on each staff-entered truck in this plan.
 * plannedTrips: "partnerId|date" -> zip of trips this plan already needs (lets later pallets join them).
 */
public final class MatchContext {
    public final LocalDate analysisDate;
    public final int rescueWindowDays;
    public final MatchWeights weights;
    public final Set<String> excludedPartners;
    public final TransportInputs transport;
    public final boolean transportAware;
    public final Map<String, Double> usedPallets = new HashMap<>();
    public final Map<String, Double> usedTruck = new HashMap<>();
    public final Map<String, String> plannedTrips = new LinkedHashMap<>();
    /** Cases assigned per partner in this plan (for the synthetic max-same-day-cases limit). */
    public final Map<String, Integer> usedCases = new HashMap<>();
    /** SYNTHETIC demo data, or null when the demo switch is off. */
    public final SyntheticData syn;

    public MatchContext(LocalDate analysisDate, int rescueWindowDays, MatchWeights weights, Set<String> excludedPartners,
                        TransportInputs transport, boolean transportAware) {
        this(analysisDate, rescueWindowDays, weights, excludedPartners, transport, transportAware, null);
    }

    public MatchContext(LocalDate analysisDate, int rescueWindowDays, MatchWeights weights, Set<String> excludedPartners,
                        TransportInputs transport, boolean transportAware, SyntheticData syn) {
        this.syn = syn;
        this.analysisDate = analysisDate;
        this.rescueWindowDays = Math.max(0, rescueWindowDays);
        this.weights = weights == null ? MatchWeights.defaults() : weights;
        this.excludedPartners = excludedPartners == null ? Set.of() : excludedPartners;
        TransportInputs base = transport == null ? new TransportInputs() : transport;
        if (syn != null) {
            TransportInputs merged = new TransportInputs();
            merged.trucks.addAll(base.trucks);
            merged.trucks.addAll(syn.trucks());
            merged.pickups.addAll(base.pickups);
            base = merged;
        }
        this.transport = base;
        this.transportAware = transportAware;
    }
}
