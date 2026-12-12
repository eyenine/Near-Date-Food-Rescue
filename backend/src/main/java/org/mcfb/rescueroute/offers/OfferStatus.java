package org.mcfb.rescueroute.offers;

import java.util.*;

/** Local workflow states. Every send / acceptance is recorded MANUALLY by staff; nothing is sent automatically. */
public enum OfferStatus {
    SUGGESTED("Suggested"),
    VERIFICATION_REQUIRED("Verification required"),
    STAFF_APPROVED("Staff approved"),
    DRAFT_PREPARED("Draft prepared"),
    OFFER_SENT("Offer sent (manually recorded)"),
    ACCEPTED("Accepted (manually recorded)"),
    DECLINED("Declined"),
    CANCELLED("Cancelled"),
    FULFILLED("Fulfilled (manually recorded)");

    public final String label;
    OfferStatus(String l) { label = l; }

    /** Active offers hold their cases locally so the same stock cannot be offered twice. */
    public boolean holdsStock() { return this != DECLINED && this != CANCELLED; }

    public boolean editable() { return this == SUGGESTED || this == VERIFICATION_REQUIRED || this == STAFF_APPROVED || this == DRAFT_PREPARED; }

    public boolean isApproved() { return this == STAFF_APPROVED || this == DRAFT_PREPARED || this == OFFER_SENT || this == ACCEPTED || this == FULFILLED; }

    private static final Map<OfferStatus, Set<OfferStatus>> NEXT = new EnumMap<>(OfferStatus.class);
    static {
        NEXT.put(SUGGESTED, EnumSet.of(VERIFICATION_REQUIRED, STAFF_APPROVED, CANCELLED));
        NEXT.put(VERIFICATION_REQUIRED, EnumSet.of(STAFF_APPROVED, CANCELLED));
        NEXT.put(STAFF_APPROVED, EnumSet.of(DRAFT_PREPARED, VERIFICATION_REQUIRED, CANCELLED));
        NEXT.put(DRAFT_PREPARED, EnumSet.of(OFFER_SENT, VERIFICATION_REQUIRED, CANCELLED));
        NEXT.put(OFFER_SENT, EnumSet.of(ACCEPTED, DECLINED, CANCELLED));
        NEXT.put(ACCEPTED, EnumSet.of(FULFILLED, CANCELLED));
        NEXT.put(DECLINED, EnumSet.noneOf(OfferStatus.class));
        NEXT.put(CANCELLED, EnumSet.noneOf(OfferStatus.class));
        NEXT.put(FULFILLED, EnumSet.noneOf(OfferStatus.class));
    }

    public boolean canMoveTo(OfferStatus s) { return NEXT.get(this).contains(s); }
    public Set<OfferStatus> next() { return NEXT.get(this); }
}
