package br.com.iamflaviops.creditcardpaymentsmatch.model;

import java.time.MonthDay;

public record BradescoEntry(
    MonthDay date,
    String amount,
    long amountCents,
    String description,
    Integer installment,
    Integer totalInstallments
) {
    public String formattedDescription() {
        if (installment != null && totalInstallments != null) {
            return String.format("%s (Parcela %02d/%02d)", description, installment, totalInstallments);
        }
        return description;
    }

    public Transaction toTransaction() {
        return new Transaction(date, amount);
    }
}
