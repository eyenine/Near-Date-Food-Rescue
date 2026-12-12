package org.mcfb.rescueroute.transport;

import java.util.ArrayList;
import java.util.List;

/**
 * STAFF-ENTERED truck run (kept separate from the exports). capacityPallets null = spare space unknown
 * (recommendations through it stay conditional). refrigerated null = unknown.
 */
public class TruckRun {
    public String id;
    public String date;
    public String departureTime;
    public List<String> stopPartnerIds = new ArrayList<>();
    public Double spareCapacityPallets;
    public Boolean refrigerated;
    public String notes;
    public String enteredAt;
    /** true = generated SYNTHETIC demo route, not staff-entered. */
    public boolean synthetic;
}
