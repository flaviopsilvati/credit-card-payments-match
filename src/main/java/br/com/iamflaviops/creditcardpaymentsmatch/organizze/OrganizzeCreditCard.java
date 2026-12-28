package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.annotation.JsonProperty;

public record OrganizzeCreditCard(
    long id,
    String name,
    @JsonProperty("closing_day") int closingDay,
    @JsonProperty("due_day") int dueDay,
    boolean archived,
    @JsonProperty("default") boolean isDefault
) {
}
