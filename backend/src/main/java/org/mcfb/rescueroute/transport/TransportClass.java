package org.mcfb.rescueroute.transport;

/** Transportation opportunity classes (UI colours: green, purple, amber, red, gray). */
public enum TransportClass {
    EXISTING_DELIVERY("Existing MCFB delivery", 1.0),
    SELF_PICKUP("Partner self-pickup", 0.9),
    CONSOLIDATED("Potential consolidated delivery", 0.7),
    DEDICATED("Dedicated new delivery required", 0.2),
    UNKNOWN("Transportation unknown", 0.4);

    public final String label;
    /** Transportation-readiness factor used in ranking (0..1). */
    public final double readiness;

    TransportClass(String label, double readiness) { this.label = label; this.readiness = readiness; }

    public boolean addsTrip() { return this == DEDICATED; }
}
