package org.mcfb.rescueroute.transport;

import java.util.ArrayList;
import java.util.List;

/** Staff-entered transportation facts. Stored in its own JSON file, never mixed into the source exports. */
public class TransportInputs {
    public List<TruckRun> trucks = new ArrayList<>();
    public List<PickupConfirmation> pickups = new ArrayList<>();
    public int nextId = 1;
}
