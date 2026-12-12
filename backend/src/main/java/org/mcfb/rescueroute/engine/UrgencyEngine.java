package org.mcfb.rescueroute.engine;

import org.mcfb.rescueroute.model.Pallet;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Morning priority engine. Shelf-life evidence order:
 * 1. date_on_label (recorded on the pallet) -> days = label - analysis date. Label type (best-by / use-by) is not
 *    in the export, so it is flagged for staff verification rather than treated as a safety rule.
 * 2. est_days_left with est_basis "category shelf life" -> ILLUSTRATIVE estimate valid on the snapshot date,
 *    shifted by (analysis date - snapshot date).
 * 3. Neither -> UNKNOWN, flagged. No shelf life is invented.
 * Sorting never resets shelf life: received_date is ignored for shelf life (it is reset when a box is sorted).
 */
public final class UrgencyEngine {

    private UrgencyEngine() {}

    public static List<PalletAnalysis> analyze(List<Pallet> pallets, LocalDate snapshot, LocalDate analysisDate,
                                               UrgencyConfig cfg, Map<String, Integer> localReservations) {
        List<PalletAnalysis> out = new ArrayList<>();
        for (Pallet p : pallets) out.add(analyzeOne(p, snapshot, analysisDate, cfg,
                localReservations == null ? 0 : localReservations.getOrDefault(p.palletId(), 0)));
        out.sort(priorityOrder());
        List<PalletAnalysis> ranked = new ArrayList<>();
        int rank = 1;
        for (PalletAnalysis a : out) ranked.add(withRank(a, rank++));
        return ranked;
    }

    /** Proposed ordering: tier, then fewest days left, then most available pounds, then pallet id. */
    public static Comparator<PalletAnalysis> priorityOrder() {
        return Comparator.<PalletAnalysis>comparingInt(a -> a.tier().order)
                .thenComparing(a -> a.daysLeft() == null ? Integer.MAX_VALUE : a.daysLeft())
                .thenComparing(a -> -(a.availableLbsEstimate() == null ? 0 : a.availableLbsEstimate()))
                .thenComparing(a -> a.pallet().palletId());
    }

    public static int exportAvailableCases(Pallet p) {
        if (p.casesOnHand() == null) return 0;
        int open = p.casesOnOpenOrders() == null ? 0 : p.casesOnOpenOrders();
        return Math.max(0, p.casesOnHand() - open);
    }

    public static Tier tierFor(Integer daysLeft, UrgencyConfig cfg) {
        if (daysLeft == null) return Tier.UNKNOWN;
        if (daysLeft <= 0) return Tier.STAFF_REVIEW;
        if (daysLeft <= cfg.criticalMax()) return Tier.CRITICAL;
        if (daysLeft <= cfg.highMax()) return Tier.HIGH;
        if (daysLeft <= cfg.elevatedMax()) return Tier.ELEVATED;
        return Tier.ROUTINE;
    }

    static PalletAnalysis analyzeOne(Pallet p, LocalDate snapshot, LocalDate analysisDate, UrgencyConfig cfg, int reserved) {
        List<String> flags = new ArrayList<>();
        List<String> verify = new ArrayList<>();
        boolean invalidQty = false;

        // --- quantities ---
        if (p.casesOnHand() == null || p.casesOnHand() < 0) { invalidQty = true; flags.add("Invalid cases_on_hand ('" + p.rawCasesOnHand() + "')"); }
        if (p.casesOnOpenOrders() == null || p.casesOnOpenOrders() < 0) { invalidQty = true; flags.add("Invalid cases_on_open_orders ('" + p.rawCasesOnOpenOrders() + "')"); }
        if (p.lbs() == null || p.lbs() < 0) { invalidQty = true; flags.add("Invalid lbs ('" + p.rawLbs() + "')"); }
        if (p.casesOnHand() != null && p.casesOnOpenOrders() != null && p.casesOnOpenOrders() > p.casesOnHand()) {
            invalidQty = true;
            flags.add("Open orders (" + p.casesOnOpenOrders() + ") exceed cases on hand (" + p.casesOnHand() + ")");
        }
        int exportAvail = invalidQty ? 0 : exportAvailableCases(p);
        int avail = Math.max(0, exportAvail - reserved);
        Double lbsEst = null;
        if (!invalidQty && p.casesOnHand() != null && p.casesOnHand() > 0 && p.lbs() != null)
            lbsEst = p.lbs() * avail / p.casesOnHand();

        // --- shelf-life evidence ---
        long shift = ChronoUnit.DAYS.between(snapshot, analysisDate);
        Integer daysLeft = null;
        String evidence, evidenceText, confidence;
        String basis = p.estBasis() == null ? "" : p.estBasis().toLowerCase();
        if (p.dateOnLabel() != null) {
            daysLeft = (int) ChronoUnit.DAYS.between(analysisDate, p.dateOnLabel());
            evidence = "LABEL";
            evidenceText = "Recorded label date " + p.dateOnLabel() + " (best-by vs use-by not recorded)";
            confidence = "High (recorded date)";
            verify.add("Confirm label type (best-by vs use-by) and condition");
            if (p.estDaysLeft() != null) {
                long expected = ChronoUnit.DAYS.between(snapshot, p.dateOnLabel());
                if (expected != p.estDaysLeft()) flags.add("est_days_left (" + p.estDaysLeft() + ") disagrees with label date (" + expected + " days at snapshot)");
            }
        } else if (!p.rawDateOnLabel().isBlank()) {
            evidence = "NONE";
            evidenceText = "Unreadable label date '" + p.rawDateOnLabel() + "'";
            confidence = "None";
            flags.add("Unreadable date_on_label");
        } else if (p.estDaysLeft() != null && basis.contains("category")) {
            daysLeft = (int) (p.estDaysLeft() - shift);
            evidence = "CATEGORY_ESTIMATE";
            evidenceText = "Category shelf-life estimate (" + p.estDaysLeft() + " days at snapshot " + snapshot + "), illustrative only";
            confidence = "Low (category estimate)";
            flags.add("No label date recorded");
            verify.add("Inspect product: shelf life is a category estimate, not a label date");
        } else if (p.estDaysLeft() != null) {
            daysLeft = (int) (p.estDaysLeft() - shift);
            evidence = "CATEGORY_ESTIMATE";
            evidenceText = "est_days_left with basis '" + p.estBasis() + "' (unrecognised basis)";
            confidence = "Low (unknown basis)";
            flags.add("Unrecognised est_basis '" + p.estBasis() + "'");
            verify.add("Inspect product: estimate basis is unclear");
        } else {
            evidence = "NONE";
            evidenceText = "No label date and no estimate (est_basis '" + p.estBasis() + "')";
            confidence = "None";
            flags.add("Missing date: no label date and no shelf-life estimate");
            verify.add("Staff to determine date or whether dating applies to this item");
        }

        if (p.isSorted()) {
            flags.add("Sorted on " + p.sortedOn() + " into " + p.itemCode() + ": received date reset to sort date; original donation "
                    + p.donationDateOnRecord() + "; shelf life NOT reset by sorting");
            if (p.receivedDate() != null && p.donationDateOnRecord() != null && p.receivedDate().isAfter(p.donationDateOnRecord()))
                flags.add("received_date is " + ChronoUnit.DAYS.between(p.donationDateOnRecord(), p.receivedDate())
                        + " day(s) newer than the donation: a received-date FIFO would treat it as fresher than it is");
        }
        if ("DOCK".equalsIgnoreCase(p.location())) flags.add("On the dock, not put away yet");
        String zone = p.location() == null || p.location().isEmpty() ? "" : p.location().substring(0, 1).toUpperCase();
        if ("Refrigerated".equalsIgnoreCase(p.storage()) && !zone.equals("C") && !"DOCK".equalsIgnoreCase(p.location()))
            flags.add("Refrigerated item at non-cooler location " + p.location());
        if ("Frozen".equalsIgnoreCase(p.storage()) && !zone.equals("F") && !"DOCK".equalsIgnoreCase(p.location()))
            flags.add("Frozen item at non-freezer location " + p.location());
        if (!invalidQty && exportAvail == 0) flags.add("Fully committed to existing orders");
        if (reserved > 0) flags.add(reserved + " case(s) locally reserved by active offers");

        Tier tier = tierFor(daysLeft, cfg);
        LocalDate lastUseful = daysLeft == null ? null : analysisDate.plusDays(Math.max(0, daysLeft));

        String nextAction;
        switch (tier) {
            case STAFF_REVIEW -> { nextAction = "Hold for staff inspection: estimate/label is at or past its date. Staff decide disposition; no automatic offer.";
                verify.add("Authorized staff food-safety check before any distribution"); }
            case CRITICAL -> nextAction = avail > 0 ? "Place today: offer to a partner distributing today or tomorrow" : "Committed: confirm existing orders ship before the date";
            case HIGH -> nextAction = avail > 0 ? "Place within 2 days: match to an upcoming distribution" : "Committed: confirm existing orders ship in time";
            case ELEVATED -> nextAction = avail > 0 ? "Plan this week: add to near-term partner orders" : "Committed: monitor";
            case ROUTINE -> nextAction = "Normal ordering process (portal)";
            default -> nextAction = "Staff to establish a date before this pallet can be prioritised";
        }
        if (invalidQty) nextAction = "Fix quantity record in Primarius (by staff) before allocating";

        String explanation = buildExplanation(p, tier, daysLeft, avail, lbsEst, evidence);
        return new PalletAnalysis(p, exportAvail, reserved, avail, lbsEst, daysLeft, evidence, evidenceText, confidence, tier, 0,
                lastUseful, flags, verify, nextAction, explanation, invalidQty);
    }

    private static String buildExplanation(Pallet p, Tier tier, Integer daysLeft, int avail, Double lbs, String evidence) {
        String src = switch (evidence) {
            case "LABEL" -> "from the recorded label date";
            case "CATEGORY_ESTIMATE" -> "a category-based estimate that requires staff verification";
            default -> "no usable date information";
        };
        String days = daysLeft == null ? "an unknown number of days" : daysLeft + " day(s)";
        String lb = lbs == null ? "" : String.format(" (~%,.0f lbs, estimated)", lbs);
        return switch (tier) {
            case STAFF_REVIEW -> "Review pallet " + p.palletId() + " (" + p.itemDescription() + ") first: it shows " + days + " remaining, " + src + ". Staff decide what happens to it.";
            case UNKNOWN -> "Pallet " + p.palletId() + " has " + src + "; it cannot be ranked by shelf life until staff confirm a date.";
            case ROUTINE -> "Pallet " + p.palletId() + " has about " + days + " remaining (" + src + "); routine ordering is fine.";
            default -> "Prioritize pallet " + p.palletId() + " (" + p.itemDescription() + ") because it has an estimated " + days
                    + " remaining and " + avail + " uncommitted case(s)" + lb + ". The days-left figure is " + src + ".";
        };
    }

    private static PalletAnalysis withRank(PalletAnalysis a, int rank) {
        return new PalletAnalysis(a.pallet(), a.exportAvailableCases(), a.locallyReservedCases(), a.availableCases(),
                a.availableLbsEstimate(), a.daysLeft(), a.evidenceType(), a.evidenceText(), a.confidence(), a.tier(), rank,
                a.lastUsefulDate(), a.flags(), a.verification(), a.nextAction(), a.explanation(), a.invalidQuantities());
    }
}
