package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.MonthDay;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

@Component
public class OrganizzeStatementMapper {

    private static final Locale PT_BR = new Locale("pt", "BR");

    public List<Transaction> toTransactions(OrganizzeInvoiceExpanded invoice) {
        if (invoice == null || invoice.transactions() == null) {
            return Collections.emptyList();
        }

        return invoice.transactions().stream()
            .filter(tx -> tx.amountCents() < 0)
            .map(tx -> new Transaction(MonthDay.from(tx.date()), formatCents(tx.amountCents())))
            .toList();
    }

    public static String formatCents(long amountCents) {
        var formatter = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(PT_BR));
        return formatter.format(BigDecimal.valueOf(Math.abs(amountCents)).movePointLeft(2));
    }
}
