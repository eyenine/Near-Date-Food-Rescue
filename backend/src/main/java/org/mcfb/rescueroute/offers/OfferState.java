package org.mcfb.rescueroute.offers;

import java.util.ArrayList;
import java.util.List;

/** Everything persisted to the local state JSON file. */
public class OfferState {
    public List<Offer> offers = new ArrayList<>();
    public List<AuditEntry> audit = new ArrayList<>();
    public String subjectTemplate = OfferService.DEFAULT_SUBJECT;
    public String bodyTemplate = OfferService.DEFAULT_BODY;
    public int nextId = 1;
}
