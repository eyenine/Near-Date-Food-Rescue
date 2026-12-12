package org.mcfb.rescueroute.engine;

/** Operational urgency tiers. Proposed thresholds for staff prioritisation, NOT food-safety determinations. */
public enum Tier {
    STAFF_REVIEW("Staff review required", 0),
    CRITICAL("Critical", 1),
    HIGH("High", 2),
    ELEVATED("Elevated", 3),
    ROUTINE("Routine", 5),
    UNKNOWN("Unknown", 4);

    public final String label;
    /** Sort order for the morning list (lower first). Unknown sits above routine so it is not buried. */
    public final int order;

    Tier(String label, int order) { this.label = label; this.order = order; }

    public boolean isRescueCandidate() { return this == CRITICAL || this == HIGH || this == ELEVATED; }
}
