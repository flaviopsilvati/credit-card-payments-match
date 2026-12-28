package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;

public record OrganizzeInvoiceTransaction(
    long id,
    String description,
    LocalDate date,
    boolean paid,
    @JsonProperty("amount_cents") long amountCents,
    @JsonProperty("total_installments") Integer totalInstallments,
    Integer installment,
    Boolean recurring,
    @JsonProperty("category_id") Long categoryId
) {
    public OrganizzeInvoiceTransaction(
            long id,
            String description,
            LocalDate date,
            boolean paid,
            long amountCents,
            Integer totalInstallments,
            Integer installment,
            Boolean recurring) {
        this(id, description, date, paid, amountCents, totalInstallments, installment, recurring, null);
    }
}
