package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrganizzeTransactionRequest(
    String description,
    LocalDate date,
    @JsonProperty("amount_cents") long amountCents,
    @JsonProperty("category_id") Long categoryId,
    String notes,
    @JsonProperty("credit_card_id") Long creditCardId,
    @JsonProperty("credit_card_invoice_id") Long creditCardInvoiceId
) {
}
