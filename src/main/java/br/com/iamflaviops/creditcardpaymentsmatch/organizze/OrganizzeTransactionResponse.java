package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;

public record OrganizzeTransactionResponse(
    long id,
    String description,
    LocalDate date,
    @JsonProperty("amount_cents") long amountCents,
    @JsonProperty("credit_card_invoice_id") Long creditCardInvoiceId
) {
}
