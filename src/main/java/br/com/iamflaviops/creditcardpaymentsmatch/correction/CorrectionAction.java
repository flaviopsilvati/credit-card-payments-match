package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;

import java.time.LocalDate;

public sealed interface CorrectionAction permits CorrectionAction.CreateAction, CorrectionAction.DeleteAction {

    LocalDate date();

    long deltaCents();

    record CreateAction(
        LocalDate date,
        long amountCents,
        String description,
        String notes,
        long creditCardId,
        long invoiceId
    ) implements CorrectionAction {
        @Override
        public long deltaCents() {
            return amountCents;
        }
    }

    record DeleteAction(OrganizzeInvoiceTransaction existing) implements CorrectionAction {
        @Override
        public LocalDate date() {
            return existing.date();
        }

        @Override
        public long deltaCents() {
            return -Math.abs(existing.amountCents());
        }
    }
}
