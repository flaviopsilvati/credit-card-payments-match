package br.com.iamflaviops.creditcardpaymentsmatch.model;

import java.time.MonthDay;

public record Transaction(MonthDay date, String amount) {
}
