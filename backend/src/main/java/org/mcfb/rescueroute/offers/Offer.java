package org.mcfb.rescueroute.offers;

import java.util.LinkedHashMap;
import java.util.Map;

/** A locally tracked partner offer (mutable bean for JSON persistence). */
public class Offer {
    public String id;
    public String palletId;
    public String itemDescription;
    public String category;
    public String storage;
    public String location;
    public String partnerId;
    public String partnerLabel;
    public int cases;
    public Double estLbs;
    public String distributionDate;
    public String transportEvidence;
    public String transportClass;
    public String transportLabel;
    public String tripDate;
    public OfferStatus status;
    public Map<String, Boolean> checks = new LinkedHashMap<>();
    public String subject;
    public String body;
    public String responseDeadline;
    public String pickupDetails;
    public String staffNotes;
    public String createdAt;
    public String updatedAt;
    public boolean demo;
}
