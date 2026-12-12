package org.mcfb.rescueroute.transport;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Local persistence for staff transport inputs. */
public class TransportStore {
    private final Path file;
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private TransportInputs inputs;

    public TransportStore(Path file) {
        this.file = file;
        TransportInputs in = new TransportInputs();
        if (file != null && Files.isRegularFile(file)) {
            try { in = mapper.readValue(file.toFile(), TransportInputs.class); }
            catch (IOException e) { throw new IllegalStateException("Could not read " + file + ": " + e.getMessage()); }
        }
        inputs = in;
    }

    public synchronized TransportInputs get() { return inputs; }

    public synchronized TruckRun addTruck(TruckRun t) {
        validateDate(t.date);
        if (t.stopPartnerIds == null || t.stopPartnerIds.isEmpty()) throw new IllegalArgumentException("A truck run needs at least one stop (partner ID)");
        if (t.spareCapacityPallets != null && t.spareCapacityPallets < 0) throw new IllegalArgumentException("Spare capacity cannot be negative");
        t.id = "TRK-" + inputs.nextId++;
        t.enteredAt = LocalDateTime.now().toString().substring(0, 19);
        t.stopPartnerIds = t.stopPartnerIds.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        inputs.trucks.add(t);
        save();
        return t;
    }

    public synchronized PickupConfirmation addPickup(PickupConfirmation p) {
        validateDate(p.date);
        if (p.partnerId == null || p.partnerId.isBlank()) throw new IllegalArgumentException("partnerId is required");
        p.id = "PU-" + inputs.nextId++;
        p.enteredAt = LocalDateTime.now().toString().substring(0, 19);
        inputs.pickups.add(p);
        save();
        return p;
    }

    public synchronized void remove(String id) {
        inputs.trucks.removeIf(t -> t.id.equals(id));
        inputs.pickups.removeIf(p -> p.id.equals(id));
        save();
    }

    public synchronized void reset() { inputs = new TransportInputs(); save(); }

    private static void validateDate(String d) {
        try { LocalDate.parse(d); } catch (Exception e) { throw new IllegalArgumentException("Date must be YYYY-MM-DD, got '" + d + "'"); }
    }

    private void save() {
        if (file == null) return;
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            mapper.writeValue(file.toFile(), inputs);
        } catch (IOException e) { throw new IllegalStateException("Could not save transport inputs: " + e.getMessage()); }
    }
}
