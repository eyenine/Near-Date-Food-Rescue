package org.mcfb.rescueroute.assistant;

import org.mcfb.rescueroute.engine.*;
import org.mcfb.rescueroute.offers.Offer;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Rule-based question answering over the deterministic results. This is NOT a language model: it matches keywords
 * and reads figures from the engines, so it cannot invent inventory, partners, quantities or safety decisions.
 */
public final class RuleAssistant {
    private RuleAssistant() {}

    public static Map<String, Object> answer(String question, List<PalletAnalysis> analyses, AllocationResult plan,
                                             List<Offer> offers, java.util.function.Function<String, List<PartnerMatch>> matcher) {
        String q = question == null ? "" : question.toLowerCase();
        StringBuilder a = new StringBuilder();
        List<String> sources = new ArrayList<>();
        String pid = findToken(question, "PID\\d+");
        if (q.contains("why") && pid != null) {
            List<PartnerMatch> m = matcher.apply(pid).stream().filter(PartnerMatch::usable).toList();
            if (m.isEmpty()) a.append("No partner currently passes every mandatory check for ").append(pid).append(".");
            else {
                PartnerMatch top = m.get(0);
                a.append(top.partnerLabel()).append(" (").append(top.partnerId()).append(") ranks first for ").append(pid).append(" with ")
                        .append(top.score()).append("/100. ").append(top.explanation()).append(" Score breakdown: ").append(top.scoreBreakdown()).append(".");
                if (!top.conditions().isEmpty()) a.append(" Conditions: ").append(String.join("; ", top.conditions())).append(".");
            }
            sources.add("MatchingEngine for " + pid);
        } else if (q.contains("existing deliver") || q.contains("added to existing") || q.contains("existing truck")) {
            List<AllocationLine> ex = plan.lines().stream().filter(l -> "EXISTING_DELIVERY".equals(l.transportClass()) || "CONSOLIDATED".equals(l.transportClass())).toList();
            a.append(ex.size()).append(" proposed line(s) can ride on a delivery that is already scheduled or add a nearby stop:");
            ex.stream().limit(12).forEach(l -> a.append("\n- ").append(l.palletId()).append(" ").append(l.itemDescription()).append(" -> ").append(l.partnerId())
                    .append(" (").append(l.transportLabel()).append("): ").append(l.transportEvidence()));
            a.append("\nTruck space and cold chain on those runs are not in the exports: Transportation must confirm.");
            sources.add("TransportEngine + AllocationEngine");
        } else if (q.contains("collect") || q.contains("themselves") || q.contains("self-pickup") || q.contains("pick up")) {
            List<AllocationLine> pu = plan.lines().stream().filter(l -> "SELF_PICKUP".equals(l.transportClass())).toList();
            a.append(pu.size()).append(" line(s) use a partner pickup already scheduled or confirmed:");
            pu.stream().limit(10).forEach(l -> a.append("\n- ").append(l.partnerId()).append(" collects ").append(l.cases()).append(" cases of ").append(l.palletId()).append(" ").append(l.itemDescription()).append(" by ").append(l.tripDate()));
            List<String> unk = plan.lines().stream().filter(l -> "UNKNOWN".equals(l.transportClass())).map(AllocationLine::partnerId).distinct().toList();
            if (!unk.isEmpty()) a.append("\nThese dock-pickup partners have no pickup scheduled and would need a call: ").append(String.join(", ", unk))
                    .append(". Historical store pickups are evidence they run pickups, not a confirmed trip.");
            sources.add("TransportEngine (p3_orders pickups, staff confirmations)");
        } else if (q.contains("dedicated") || q.contains("reduce") || q.contains("fewer trips")) {
            List<AllocationLine> d = plan.lines().stream().filter(l -> "DEDICATED".equals(l.transportClass())).toList();
            if (d.isEmpty()) a.append("The current plan needs no dedicated trips: every line rides on an existing delivery, a partner pickup, a consolidated stop, or still needs a call (transport unknown).");
            else {
                a.append(d.size()).append(" line(s) need a dedicated run because the partner normally gets deliveries and no truck is scheduled to it or its ZIP/town before the distribution:");
                d.forEach(l -> a.append("\n- ").append(l.partnerId()).append(" (").append(l.partnerTown()).append(" ").append(l.partnerZip()).append(") on ").append(l.tripDate()).append(": ").append(l.palletId()));
            }
            a.append("\nTo reduce trips: enter confirmed truck runs and spare space in the Transportation Planner, or confirm partner pickups; the plan re-routes automatically.");
            sources.add("AllocationEngine transport classes");
        } else if (q.contains("unmatched") || q.contains("remain") || q.contains("left over")) {
            Map<String, Object> mt = plan.metrics();
            a.append("Of ~").append(mt.get("urgentLbsAvailableEst")).append(" lbs of urgent uncommitted stock (critical/high/elevated), the plan places ~")
                    .append(mt.get("urgentLbsAllocatedEst")).append(" lbs (").append(mt.get("urgentCoveragePct")).append("%). ")
                    .append(plan.unmatched().size()).append(" pallet(s) still have unplaced stock (~").append(mt.get("urgentLbsUnallocatedEst")).append(" lbs).");
            plan.unmatched().stream().limit(5).forEach(u -> a.append("\n- ").append(u.palletId()).append(" ").append(u.itemDescription()).append(": ").append(u.reason()));
            sources.add("AllocationEngine plan metrics");
        } else if (q.contains("refriger") || q.contains("cooler") || q.contains("cold") || q.contains("frozen") || q.contains("freezer")) {
            List<AllocationLine> cold = plan.lines().stream().filter(l -> !"Dry".equalsIgnoreCase(l.storage())).toList();
            a.append(cold.size()).append(" proposed allocation(s) involve refrigerated or frozen food and need cold-chain verification:");
            cold.stream().limit(10).forEach(l -> a.append("\n- ").append(l.palletId()).append(" ").append(l.itemDescription()).append(" (").append(l.storage())
                    .append(") -> ").append(l.partnerId()).append(", ").append(l.cases()).append(" cases on ").append(l.distributionDate()));
            sources.add("AllocationEngine plan lines");
        } else if (q.contains("draft") || q.contains("offer for")) {
            List<Offer> ap = offers.stream().filter(o -> o.status.isApproved() && o.status.holdsStock()).toList();
            if (ap.isEmpty()) a.append("There are no staff-approved offers yet. Approve allocations in the Offer Center first; drafts are generated from the editable template and are never sent automatically.");
            else ap.forEach(o -> a.append("\n--- ").append(o.id).append(" to ").append(o.partnerId).append(" ---\nSubject: ").append(o.subject).append("\n").append(o.body).append("\n"));
            sources.add("Offer Center (local state)");
        } else if (q.contains("decline") || q.contains("reject")) {
            a.append("When staff record a decline, the offer's cases are released back to the local pool immediately, that partner is excluded for the pallet, "
                    + "and the Offer Center shows the next-ranked eligible partners for the same pallet. Nothing is sent automatically; staff choose the next offer.");
            sources.add("Offer workflow rules");
        } else if (matchesCategory(q) != null) {
            String cat = matchesCategory(q);
            List<PalletAnalysis> ps = analyses.stream().filter(x -> x.tier().isRescueCandidate() && x.availableCases() > 0
                    && x.pallet().category().toLowerCase().contains(cat)).limit(3).toList();
            if (ps.isEmpty()) a.append("No urgent uncommitted ").append(cat).append(" pallets for this date.");
            for (PalletAnalysis p : ps) {
                List<PartnerMatch> m = matcher.apply(p.pallet().palletId()).stream().filter(PartnerMatch::usable).limit(3).toList();
                a.append(p.pallet().palletId()).append(" ").append(p.pallet().itemDescription()).append(" (").append(p.daysLeft()).append(" day(s) left, ")
                        .append(p.availableCases()).append(" cases): ");
                a.append(m.isEmpty() ? "no eligible partner in the window." : m.stream().map(x -> x.partnerId() + " on " + x.nextDistributionDate() + " (" + x.score() + ", " + x.status().toLowerCase() + ")").collect(Collectors.joining(", ")));
                a.append("\n");
            }
            sources.add("UrgencyEngine + MatchingEngine");
        } else {
            List<PalletAnalysis> top = analyses.stream().filter(x -> x.tier() == Tier.STAFF_REVIEW || x.tier() == Tier.CRITICAL || x.tier() == Tier.HIGH).limit(10).toList();
            a.append("This morning, review these first (staff review, critical and high tiers):");
            top.forEach(x -> a.append("\n- ").append(x.pallet().palletId()).append(" ").append(x.pallet().itemDescription()).append(" @ ").append(x.pallet().location())
                    .append(": ").append(x.tier().label).append(", ").append(x.daysLeft()).append(" day(s), ").append(x.availableCases()).append(" free cases (").append(x.evidenceType().toLowerCase()).append(")"));
            sources.add("UrgencyEngine morning list");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", "rule-based (no AI model connected)");
        out.put("answer", a.toString().trim());
        out.put("sources", sources);
        return out;
    }

    private static String matchesCategory(String q) {
        for (String c : List.of("bread", "bakery", "produce", "fruit", "dairy", "deli", "meat", "frozen"))
            if (q.contains(c)) return switch (c) { case "bread" -> "bakery"; case "fruit" -> "produce"; default -> c; };
        return null;
    }

    private static String findToken(String s, String regex) {
        if (s == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE).matcher(s);
        return m.find() ? m.group().toUpperCase() : null;
    }
}
