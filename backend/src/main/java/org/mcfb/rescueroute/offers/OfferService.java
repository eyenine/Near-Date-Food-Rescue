package org.mcfb.rescueroute.offers;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;

/**
 * Human-in-the-loop offer book. Local state only (JSON file); it never contacts partners or writes to Primarius.
 * Invariant: for every pallet, cases held by active offers <= available uncommitted cases in the export.
 */
public class OfferService {

    public static final String DEFAULT_SUBJECT = "Food rescue opportunity: [Item]";
    public static final String DEFAULT_BODY = """
            Hello [Partner Name],

            MCFB has approximately [Quantity] cases of [Food Category] ([Item]) potentially available for your upcoming distribution on [Date].

            Proposed pickup or delivery: [Transport]. Details: [Pickup]
            Handling: [Handling]

            Please confirm whether your agency can accept this quantity by [Deadline].

            This offer is subject to final MCFB verification and confirmation.

            Thank you for helping us reduce food waste and serve our community.

            Montgomery County Food Bank (reference: pallet [Pallet])""";

    public static final List<String> CHECKS = List.of(
            "Food condition inspected by authorized staff",
            "Label / date information verified",
            "Partner storage confirmed for this item",
            "Pickup or delivery arrangement confirmed");

    private final Path stateFile;
    private final Function<String, Integer> exportAvailable; // palletId -> max(0, on hand - open orders); null if unknown
    private final ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private OfferState state;

    public OfferService(Path stateFile, Function<String, Integer> exportAvailable) {
        this.stateFile = stateFile;
        this.exportAvailable = exportAvailable;
        this.state = loadState();
    }

    private OfferState loadState() {
        if (stateFile != null && Files.isRegularFile(stateFile)) {
            try { return mapper.readValue(stateFile.toFile(), OfferState.class); }
            catch (IOException e) { throw new OfferException("Could not read local state file " + stateFile + ": " + e.getMessage()); }
        }
        return new OfferState();
    }

    private void save() {
        if (stateFile == null) return;
        try {
            if (stateFile.getParent() != null) Files.createDirectories(stateFile.getParent());
            Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
            mapper.writeValue(tmp.toFile(), state);
            Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new OfferException("Could not save local state: " + e.getMessage());
        }
    }

    public synchronized List<Offer> list() { return new ArrayList<>(state.offers); }
    public synchronized List<AuditEntry> audit() { return new ArrayList<>(state.audit); }
    public synchronized Map<String, String> templates() { return Map.of("subject", state.subjectTemplate, "body", state.bodyTemplate); }

    public synchronized void setTemplates(String subject, String body) {
        if (subject != null && !subject.isBlank()) state.subjectTemplate = subject;
        if (body != null && !body.isBlank()) state.bodyTemplate = body;
        log(null, "TEMPLATE_UPDATED", null, null, "Message template edited");
        save();
    }

    /** Cases held by active offers, per pallet (optionally ignoring one offer). */
    public synchronized Map<String, Integer> reservations(String ignoreOfferId) {
        Map<String, Integer> m = new HashMap<>();
        for (Offer o : state.offers)
            if (o.status.holdsStock() && !o.id.equals(ignoreOfferId)) m.merge(o.palletId, o.cases, Integer::sum);
        return m;
    }

    public synchronized int freeCases(String palletId, String ignoreOfferId) {
        Integer avail = exportAvailable.apply(palletId);
        if (avail == null) throw new OfferException("Unknown pallet " + palletId);
        return Math.max(0, avail - reservations(ignoreOfferId).getOrDefault(palletId, 0));
    }

    public synchronized Offer create(Offer req) {
        if (req.palletId == null || req.partnerId == null) throw new OfferException("palletId and partnerId are required");
        if (req.cases <= 0) throw new OfferException("Cases must be a whole number greater than 0");
        for (Offer o : state.offers)
            if (o.status.holdsStock() && o.palletId.equals(req.palletId) && o.partnerId.equals(req.partnerId))
                throw new OfferException("An active offer " + o.id + " already exists for pallet " + req.palletId + " and partner " + req.partnerId);
        int free = freeCases(req.palletId, null);
        if (req.cases > free)
            throw new OfferException("Only " + free + " uncommitted case(s) of " + req.palletId + " are free after existing orders and active offers; requested " + req.cases);
        Offer o = new Offer();
        o.id = "OFF-" + String.format("%04d", state.nextId++);
        o.palletId = req.palletId; o.itemDescription = req.itemDescription; o.category = req.category; o.storage = req.storage;
        o.location = req.location; o.partnerId = req.partnerId; o.partnerLabel = req.partnerLabel; o.cases = req.cases;
        o.estLbs = req.estLbs; o.distributionDate = req.distributionDate; o.transportEvidence = req.transportEvidence;
        o.transportClass = req.transportClass; o.transportLabel = req.transportLabel; o.tripDate = req.tripDate;
        o.responseDeadline = req.responseDeadline; o.demo = req.demo;
        o.pickupDetails = req.pickupDetails == null || req.pickupDetails.isBlank() ? "To be arranged" : req.pickupDetails;
        o.staffNotes = req.staffNotes == null ? "" : req.staffNotes;
        for (String c : CHECKS) o.checks.put(c, false);
        o.status = OfferStatus.VERIFICATION_REQUIRED;
        o.createdAt = o.updatedAt = now();
        renderMessage(o);
        state.offers.add(o);
        log(o, "CREATED", null, o.status, o.cases + " case(s) held locally" + (o.demo ? " [DEMO]" : ""));
        save();
        return o;
    }

    /** Edit details before the offer is sent. Changing the quantity of an approved offer sends it back to verification. */
    public synchronized Offer update(String id, Offer patch) {
        Offer o = get(id);
        if (!o.status.editable()) throw new OfferException("Offer " + id + " is " + o.status.label + " and can no longer be edited");
        if (patch.cases > 0 && patch.cases != o.cases) {
            int free = freeCases(o.palletId, o.id);
            if (patch.cases > free) throw new OfferException("Only " + free + " case(s) of " + o.palletId + " are free; cannot set " + patch.cases);
            log(o, "QUANTITY_CHANGED", o.status, o.status, o.cases + " -> " + patch.cases);
            o.cases = patch.cases;
            if (o.estLbs != null && patch.estLbs != null) o.estLbs = patch.estLbs;
            if (o.status.isApproved()) { log(o, "STATUS", o.status, OfferStatus.VERIFICATION_REQUIRED, "Re-verify after quantity change"); o.status = OfferStatus.VERIFICATION_REQUIRED; }
        }
        if (patch.checks != null && !patch.checks.isEmpty()) {
            for (Map.Entry<String, Boolean> e : patch.checks.entrySet())
                if (o.checks.containsKey(e.getKey()) && !Objects.equals(o.checks.get(e.getKey()), e.getValue())) {
                    o.checks.put(e.getKey(), e.getValue());
                    log(o, "CHECK", o.status, o.status, (Boolean.TRUE.equals(e.getValue()) ? "Ticked: " : "Unticked: ") + e.getKey());
                }
        }
        if (patch.responseDeadline != null) o.responseDeadline = patch.responseDeadline;
        if (patch.pickupDetails != null) o.pickupDetails = patch.pickupDetails;
        if (patch.staffNotes != null) o.staffNotes = patch.staffNotes;
        if (patch.subject != null) o.subject = patch.subject;
        if (patch.body != null) o.body = patch.body;
        o.updatedAt = now();
        save();
        return o;
    }

    public synchronized Offer regenerateMessage(String id) {
        Offer o = get(id);
        renderMessage(o);
        o.updatedAt = now();
        save();
        return o;
    }

    public synchronized Offer transition(String id, OfferStatus to, String note) {
        Offer o = get(id);
        if (!o.status.canMoveTo(to))
            throw new OfferException("Cannot move offer " + id + " from " + o.status.label + " to " + to.label);
        if (to == OfferStatus.STAFF_APPROVED && o.checks.values().stream().anyMatch(v -> !Boolean.TRUE.equals(v)))
            throw new OfferException("All staff verification checks must be ticked before approval");
        if (to == OfferStatus.DRAFT_PREPARED) renderMessageIfBlank(o);
        OfferStatus from = o.status;
        o.status = to;
        o.updatedAt = now();
        String n = (note == null ? "" : note);
        if (!to.holdsStock()) n = (n.isEmpty() ? "" : n + "; ") + o.cases + " case(s) released back to the local pool";
        log(o, "STATUS", from, to, n);
        save();
        return o;
    }

    public synchronized Offer get(String id) {
        return state.offers.stream().filter(x -> x.id.equals(id)).findFirst()
                .orElseThrow(() -> new OfferException("Offer " + id + " not found"));
    }

    /** Removes all local offers and audit entries (demo reset). Source exports are untouched. */
    public synchronized void reset() {
        state = new OfferState();
        save();
    }

    private void renderMessageIfBlank(Offer o) { if (o.body == null || o.body.isBlank()) renderMessage(o); }

    private void renderMessage(Offer o) {
        o.subject = fill(state.subjectTemplate, o);
        o.body = fill(state.bodyTemplate, o);
    }

    private static String fill(String t, Offer o) {
        return t.replace("[Partner Name]", nz(o.partnerLabel, o.partnerId))
                .replace("[Quantity]", String.valueOf(o.cases))
                .replace("[Food Category]", nz(o.category, "food").toLowerCase())
                .replace("[Item]", nz(o.itemDescription, "assorted items"))
                .replace("[Date]", nz(o.distributionDate, "your next distribution"))
                .replace("[Pickup]", nz(o.pickupDetails, "To be arranged"))
                .replace("[Transport]", nz(o.transportLabel, "To be arranged"))
                .replace("[Handling]", handling(o.storage))
                .replace("[Deadline]", nz(o.responseDeadline, "[staff to set deadline]"))
                .replace("[Pallet]", nz(o.palletId, ""));
    }

    private static String handling(String storage) {
        if ("Refrigerated".equalsIgnoreCase(storage)) return "Keep refrigerated; please have cooler space ready.";
        if ("Frozen".equalsIgnoreCase(storage)) return "Keep frozen; please have freezer space ready.";
        return "Dry storage.";
    }

    private static String nz(String s, String d) { return s == null || s.isBlank() ? d : s; }

    private void log(Offer o, String action, OfferStatus from, OfferStatus to, String note) {
        state.audit.add(new AuditEntry(now(), o == null ? null : o.id, o == null ? null : o.palletId, o == null ? null : o.partnerId,
                action, from == null ? null : from.name(), to == null ? null : to.name(), note));
    }

    private static String now() { return LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).substring(0, 19); }
}
