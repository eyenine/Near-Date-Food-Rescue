package org.mcfb.rescueroute.model;

import java.time.LocalDate;

/**
 * A portal order from p3_orders.csv (problem-3 sample data). Used only as transport evidence:
 * an MCFB truck or partner trip that is already scheduled for a date.
 */
public record ScheduledOrder(String orderNo, String partnerId, LocalDate requestedDate, String deliveryOrPickup, String status) {
    public boolean isDelivery() { return "Delivery".equalsIgnoreCase(deliveryOrPickup); }
}
