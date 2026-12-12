package org.mcfb.rescueroute.engine;

/**
 * Configurable thresholds in days remaining: <=0 staff review, <=criticalMax critical, <=highMax high,
 * <=elevatedMax elevated, otherwise routine. Defaults follow the team spec (1 / 2 / 5).
 */
public record UrgencyConfig(int criticalMax, int highMax, int elevatedMax) {
    public static UrgencyConfig defaults() { return new UrgencyConfig(1, 2, 5); }
}
