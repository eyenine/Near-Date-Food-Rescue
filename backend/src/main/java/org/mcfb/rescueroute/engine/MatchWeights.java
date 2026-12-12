package org.mcfb.rescueroute.engine;

/**
 * Ranking weights (percent). Storage is a mandatory eligibility check, not a weight. Factors that cannot be computed
 * from the data are dropped and the remaining weights re-normalised (shown in every score breakdown).
 */
public record MatchWeights(double timing, double transport, double capacity, double proximity) {
    public static MatchWeights defaults() { return new MatchWeights(35, 30, 20, 15); }

    /** Baseline A (partner-only): timing and capacity only; transport and geography ignored. */
    public static MatchWeights partnerOnly() { return new MatchWeights(35, 0, 20, 0); }
}
