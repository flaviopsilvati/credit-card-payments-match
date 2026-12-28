package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;

public record OrganizzeInvoice(
    long id,
    LocalDate date,
    @JsonProperty("starting_date") LocalDate startingDate,
    @JsonProperty("closing_date") LocalDate closingDate,
    @JsonProperty("amount_cents") long amountCents,
    @JsonProperty("payment_amount_cents") long paymentAmountCents,
    @JsonProperty("balance_cents") long balanceCents,
    @JsonProperty("credit_card_id") long creditCardId
) {
}
