package org.mcfb.rescueroute.report;

import org.mcfb.rescueroute.engine.*;
import org.mcfb.rescueroute.offers.Offer;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** Printable black-and-white US Letter action sheet and CSV exports for warehouse leads (no Claude seat needed). */
public final class WarehouseReport {
    private WarehouseReport() {}

    public record Row(String section, String palletId, String location, String item, String urgency, Integer daysLeft,
                      int availableCases, String destination, Integer quantity, String distributionDate, String transport,
                      String pickup, String verification, String approval, String notes) {}

    public static List<Row> rows(LocalDate date, List<PalletAnalysis> analyses, AllocationResult plan, List<Offer> offers) {
        Map<String, PalletAnalysis> byId = analyses.stream().collect(Collectors.toMap(a -> a.pallet().palletId(), a -> a));
        List<Row> rows = new ArrayList<>();
        Set<String> offered = new HashSet<>();
        for (Offer o : offers) {
            if (!o.status.holdsStock()) continue;
            offered.add(o.palletId + "|" + o.partnerId);
            if (!o.status.isApproved() || o.status.name().equals("FULFILLED")) continue;
            PalletAnalysis a = byId.get(o.palletId);
            rows.add(new Row("A. APPROVED - pull and stage", o.palletId, o.location, o.itemDescription, a == null ? "" : a.tier().label,
                    a == null ? null : a.daysLeft(), a == null ? 0 : a.exportAvailableCases(), o.partnerId + " " + nz(o.partnerLabel),
                    o.cases, nz(o.distributionDate), nz(o.transportLabel), nz(o.pickupDetails), "Staff checks completed (" + o.id + ")", o.status.label, nz(o.staffNotes)));
        }
        List<AllocationLine> planLines = new ArrayList<>(plan.lines());
        planLines.sort(Comparator.comparing((AllocationLine l) -> l.status().equals("CONDITIONAL") ? 1 : 0));
        for (AllocationLine l : planLines) {
            if (offered.contains(l.palletId() + "|" + l.partnerId())) continue;
            PalletAnalysis a = byId.get(l.palletId());
            rows.add(new Row(l.status().equals("CONDITIONAL") ? "C. CONDITIONAL RECOMMENDATION - verify first, do not move" : "B. PROPOSED, NOT YET APPROVED - do not move", l.palletId(), l.location(), l.itemDescription(), l.tier(),
                    l.daysLeft(), a == null ? 0 : a.availableCases(), l.partnerId() + " " + l.partnerLabel(), l.cases(),
                    String.valueOf(l.distributionDate()), l.transportLabel(), (l.tripDate() == null ? "Trip date to arrange" : "Trip by " + l.tripDate()) + (l.truckId() == null ? "" : " on " + l.truckId()), String.join("; ", l.staffChecks()),
                    l.status().equals("CONDITIONAL") ? "Awaiting approval (conditional)" : "Awaiting approval", ""));
        }
        for (PalletAnalysis a : analyses) {
            if (a.tier() != Tier.STAFF_REVIEW && a.tier() != Tier.UNKNOWN) continue;
            if (a.tier() == Tier.UNKNOWN && a.pallet().category() != null && a.pallet().category().startsWith("Non-food")) continue;
            rows.add(new Row("D. HOLD FOR STAFF REVIEW - do not distribute until checked", a.pallet().palletId(), a.pallet().location(),
                    a.pallet().itemDescription(), a.tier().label, a.daysLeft(), a.availableCases(), "-", null, "-", "-", "-",
                    String.join("; ", a.verification()), "Staff decision needed", ""));
        }
        return rows;
    }

    public static String csv(List<Row> rows, LocalDate date, LocalDate snapshot) {
        StringBuilder sb = new StringBuilder();
        sb.append("analysis_date,data_snapshot,section,pallet_id,location,item,urgency,days_left,available_cases,proposed_destination,proposed_cases,distribution_deadline,transport_method,pickup_or_delivery,required_verification,approval_status,staff_notes\n");
        for (Row r : rows)
            sb.append(String.join(",", List.of(date.toString(), snapshot.toString(), q(r.section()), q(r.palletId()), q(r.location()), q(r.item()),
                    q(r.urgency()), r.daysLeft() == null ? "" : r.daysLeft().toString(), String.valueOf(r.availableCases()), q(r.destination()),
                    r.quantity() == null ? "" : r.quantity().toString(), q(r.distributionDate()), q(r.transport()), q(r.pickup()), q(r.verification()),
                    q(r.approval()), q(r.notes())))).append('\n');
        return sb.toString();
    }

    public static String html(List<Row> rows, LocalDate date, LocalDate snapshot) {
        StringBuilder sb = new StringBuilder();
        sb.append("""
                <!DOCTYPE html><html><head><meta charset="utf-8"><title>Warehouse action sheet</title><style>
                @page { size: letter landscape; margin: 0.4in; }
                body { font-family: Arial, Helvetica, sans-serif; color:#000; font-size: 10.5pt; margin: 0.3in; }
                h1 { font-size: 16pt; margin: 0 0 2px; } h2 { font-size: 12pt; margin: 14px 0 4px; border-bottom: 2px solid #000; }
                .meta { font-size: 9.5pt; margin-bottom: 6px; } .note { border: 1.5px solid #000; padding: 5px 8px; font-size: 9pt; margin: 6px 0; }
                table { width: 100%; border-collapse: collapse; page-break-inside: auto; } tr { page-break-inside: avoid; }
                th, td { border: 1px solid #000; padding: 3px 4px; vertical-align: top; text-align: left; }
                th { background: #ddd; font-size: 9pt; } td.box { width: 22px; } td.notes { width: 120px; }
                .ver { font-size: 8.5pt; } .crit { font-weight: bold; text-decoration: underline; }
                .noprint { margin: 8px 0; } @media print { .noprint { display: none; } }
                </style></head><body>
                <div class="noprint"><button onclick="window.print()">Print this sheet</button></div>
                """);
        sb.append("<h1>Nourish AI: Warehouse &amp; Transportation Action Sheet</h1>");
        sb.append("<div class='meta'><b>Analysis date:</b> ").append(date).append(" &nbsp; | &nbsp; <b>Inventory snapshot:</b> ").append(snapshot)
                .append(" 6:30 AM export (static; re-check pallet before pulling) &nbsp; | &nbsp; <b>Lead:</b> ________________ &nbsp; <b>Printed:</b> ____:____</div>");
        sb.append("<div class='note'>Only section A may be pulled and staged. Sections B and C are system recommendations that staff have NOT approved (C needs verification first). "
                + "Section D must be held for an authorized staff check. This sheet does not decide food safety. Days left are from the label when recorded, otherwise an illustrative category estimate.</div>");
        String current = null;
        for (Row r : rows) {
            if (!r.section().equals(current)) {
                if (current != null) sb.append("</tbody></table>");
                current = r.section();
                sb.append("<h2>").append(esc(current)).append("</h2><table><thead><tr><th>Done</th><th>Pallet</th><th>Location</th><th>Item</th><th>Urgency</th><th>Days left</th>"
                        + "<th>Avail. cases</th><th>Destination</th><th>Qty (cases)</th><th>Distribution deadline</th><th>Transport</th><th>Pickup / delivery time</th><th>Verify</th><th>Status</th><th>Notes</th></tr></thead><tbody>");
            }
            boolean crit = "Critical".equals(r.urgency()) || "Staff review required".equals(r.urgency());
            sb.append("<tr><td class='box'>&#9744;</td><td><b>").append(esc(r.palletId())).append("</b></td><td><b>").append(esc(r.location()))
                    .append("</b></td><td>").append(esc(r.item())).append("</td><td").append(crit ? " class='crit'" : "").append(">").append(esc(r.urgency()))
                    .append("</td><td>").append(r.daysLeft() == null ? "?" : r.daysLeft()).append("</td><td>").append(r.availableCases())
                    .append("</td><td>").append(esc(r.destination())).append("</td><td><b>").append(r.quantity() == null ? "-" : r.quantity())
                    .append("</b></td><td>").append(esc(r.distributionDate())).append("</td><td>").append(esc(r.transport())).append("</td><td class='ver'>").append(esc(r.pickup()))
                    .append("</td><td class='ver'>").append(esc(r.verification())).append("</td><td>").append(esc(r.approval()))
                    .append("</td><td class='notes'>").append(esc(r.notes())).append("</td></tr>");
        }
        if (current != null) sb.append("</tbody></table>");
        else sb.append("<p>No actions for this date.</p>");
        sb.append("<p class='meta'>Generated by Nourish AI from static exports. Nothing on this sheet was written to Primarius. Staff sign-off: ____________________</p></body></html>");
        return sb.toString();
    }

    private static String nz(String s) { return s == null ? "" : s; }
    private static String q(String s) { return s == null ? "" : "\"" + s.replace("\"", "\"\"") + "\""; }
    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
