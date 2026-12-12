package org.mcfb.rescueroute.transport;

/** STAFF-ENTERED confirmation that a partner will come to the MCFB dock on a date. */
public class PickupConfirmation {
    public String id;
    public String partnerId;
    public String date;
    public String time;
    public Double capacityPallets;
    public String notes;
    public String enteredAt;
}
