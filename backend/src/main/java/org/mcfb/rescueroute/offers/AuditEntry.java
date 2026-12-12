package org.mcfb.rescueroute.offers;

public record AuditEntry(String at, String offerId, String palletId, String partnerId, String action, String from, String to, String note) {
}
