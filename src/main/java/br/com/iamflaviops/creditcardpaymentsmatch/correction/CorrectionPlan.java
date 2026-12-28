package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import java.time.LocalDate;
import java.util.List;

public record CorrectionPlan(
    long creditCardId,
    long invoiceId,
    LocalDate invoiceDueDate,
    long bradescoTotalCents,
    long organizzeTotalCents,
    long organizzeCreditsCents,
    List<CorrectionAction> actions
) {
    public boolean isEmpty() {
        return actions.isEmpty();
    }

    public long currentDiffCents() {
        return bradescoTotalCents - organizzeTotalCents;
    }

    public long projectedOrganizzeTotalCents() {
        return organizzeTotalCents + actions.stream()
            .mapToLong(CorrectionAction::deltaCents)
            .sum();
    }

    public long projectedDiffCents() {
        return bradescoTotalCents - projectedOrganizzeTotalCents();
    }
}
