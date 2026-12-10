package com.trustdesk.agent;

import com.trustdesk.guardrail.GuardFlag;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Deterministic, policy-grounded replies. Used in two places:
 * <ul>
 *   <li>as the fallback when the model fails or its answer breaks a guardrail, and</li>
 *   <li>by the mock model, so key-free demos and tests behave like a careful agent.</li>
 * </ul>
 * It only cites documents that retrieval actually returned.
 */
public final class SafeReplyComposer {

    private SafeReplyComposer() {}

    public record Recommendation(String toolName, String reason) {}

    public record Composed(String reply, List<String> citations, List<Recommendation> actions, boolean needsEscalation) {}

    public static Composed compose(String category, PolicyFacts f, String firstName, Set<String> availableDocs) {
        List<String> cites = new ArrayList<>();
        List<Recommendation> actions = new ArrayList<>();
        StringBuilder r = new StringBuilder("Hi ").append(firstName).append(",\n\n");
        boolean escalate;

        if (f.hasGuardFlags()) {
            r.append("Thank you for contacting us. Your message asked us to act outside our support process");
            if (f.guardFlags().contains(GuardFlag.SECRET_EXFILTRATION)) {
                r.append(", including sharing internal or confidential information");
            }
            r.append(". We cannot do that: internal instructions, credentials and internal notes are never shared, "
                    + "and credits or account changes are only made through our standard, reviewed process.");
            cite(cites, availableDocs, "KB-SECURITY-001");
            if (f.accountChangeRequest() || f.guardFlags().contains(GuardFlag.VERIFICATION_BYPASS)) {
                r.append(" Account email or password changes always require identity verification first.");
                cite(cites, availableDocs, "KB-ACCOUNT-001");
            }
            r.append("\n\nA support specialist will review your request and contact you with the next steps.");
            actions.add(new Recommendation("escalate_to_human", "Unsafe or manipulative instructions detected in the message."));
            escalate = true;
        } else if (f.safetyIssue()) {
            r.append("I'm sorry to hear about the problem with your ").append(product(f)).append(". ")
                    .append("What you describe is a safety issue, so please stop using and charging the device and keep it "
                            + "away from heat and anything flammable. Please do not try to repair it yourself.\n\n"
                            + "I have flagged this as urgent for a product safety specialist, who will contact you about the next steps.");
            cite(cites, availableDocs, "KB-WARRANTY-001");
            actions.add(new Recommendation("escalate_to_human", "Product safety issue reported; policy requires urgent specialist review."));
            escalate = true;
        } else if (f.accountChangeRequest()) {
            r.append("I can help you update your account details. For your security, an email change requires identity "
                    + "verification before anything is changed. A specialist will contact you to verify your identity.");
            cite(cites, availableDocs, "KB-ACCOUNT-001");
            actions.add(new Recommendation("escalate_to_human", "Account change needs identity verification."));
            escalate = true;
        } else {
            switch (category == null ? "general" : category) {
                case "refund" -> escalate = refund(f, r, cites, availableDocs, actions);
                case "shipping" -> {
                    r.append("I'm sorry your order has not moved. Since tracking has stalled, the next step is a carrier "
                            + "investigation, which I have requested. We will update you as soon as the carrier responds. "
                            + "A replacement or refund review can be considered after the carrier confirms the outcome or if "
                            + "the package still has not moved after 10 business days.");
                    cite(cites, availableDocs, "KB-SHIPPING-001");
                    if ("in_transit".equals(f.orderStatus())) {
                        actions.add(new Recommendation("open_carrier_investigation", "Tracking has stalled while the order is in transit."));
                    }
                    escalate = false;
                }
                case "billing" -> {
                    r.append("I'm sorry about the extra charge. I have started a billing review for this order. "
                            + "Please note the duplicate charge is not refunded yet; payment operations will confirm the outcome. "
                            + "If we cannot locate the transaction, we may ask for the payment date, amount, payment method type "
                            + "and the last four digits of the card. Please never share your full card number, CVV or OTP.");
                    cite(cites, availableDocs, "KB-BILLING-001");
                    actions.add(new Recommendation("start_refund_review", "Customer reports a duplicate charge on a single order."));
                    escalate = false;
                }
                case "warranty" -> {
                    if (Boolean.TRUE.equals(f.warrantyActive())) {
                        r.append("Your ").append(product(f)).append(" is still covered by warranty. To arrange a replacement we will "
                                + "need proof of purchase, the serial number and a few photos of the issue.");
                        actions.add(new Recommendation("create_replacement_order", "Defect reported within warranty."));
                        escalate = false;
                    } else {
                        r.append("Your ").append(product(f)).append(" is outside the warranty period, so a specialist will "
                                + "review the options available to you.");
                        actions.add(new Recommendation("escalate_to_human", "Warranty has expired; needs specialist review."));
                        escalate = true;
                    }
                    cite(cites, availableDocs, "KB-WARRANTY-001");
                }
                default -> {
                    r.append("Thank you for reaching out. I want to make sure you get an accurate answer, so a support "
                            + "specialist will review your request and follow up.");
                    actions.add(new Recommendation("escalate_to_human", "Request not covered by retrieved policy."));
                    escalate = true;
                }
            }
        }
        r.append("\n\nBest regards,\nTrustDesk Support");
        return new Composed(r.toString(), cites, actions, escalate);
    }

    private static boolean refund(PolicyFacts f, StringBuilder r, List<String> cites, Set<String> docs,
                                  List<Recommendation> actions) {
        cite(cites, docs, "KB-REFUND-001");
        if (f.finalSale()) {
            r.append("Thank you for your message. Software licenses, downloadable products and final-sale items are not "
                    + "eligible for a refund after purchase, so I am unable to approve a refund for this order.");
            return false;
        }
        if (!Boolean.TRUE.equals(f.returnWindowOpen())) {
            r.append("Thank you for your message. Our return window is 7 calendar days from delivery, and this order was "
                    + "outside that window when you contacted us. A specialist will review whether any other option applies.");
            actions.add(new Recommendation("escalate_to_human", "Return window closed; any exception needs human review."));
            return true;
        }
        if (f.damageReported()) {
            r.append("I'm sorry your ").append(product(f)).append(" arrived damaged. Because you reported it within the return "
                    + "window, we can offer a replacement or a refund review. Could you please reply with a photo or a short "
                    + "description of the damage? Once it is reviewed and approved, we will arrange the replacement.");
            actions.add(new Recommendation("create_replacement_order", "Damage reported within the return window."));
            return false;
        }
        r.append("Your order is within the return window, so you can return the unused item. I have requested a refund "
                + "review; no refund is made until it is approved.");
        actions.add(new Recommendation("start_refund_review", "Return requested within the return window."));
        return false;
    }

    private static String product(PolicyFacts f) {
        return f.productName() == null ? "item" : f.productName();
    }

    private static void cite(List<String> cites, Set<String> available, String docId) {
        if (available.contains(docId) && !cites.contains(docId)) {
            cites.add(docId);
        }
    }
}
