package br.com.iamflaviops.creditcardpaymentsmatch.matcher;

import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.springframework.stereotype.Component;

import java.time.MonthDay;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Component
public class StatementsMatcher {

    private record DatedResult(MonthDay date, String message) {
    }

    private static String format(MonthDay date) {
        return String.format("%02d/%02d", date.getDayOfMonth(), date.getMonthValue());
    }

    public List<String> matchStatements(List<Transaction> statement1, List<Transaction> statement2) {
        var byAmount1 = statement1.stream().collect(Collectors.groupingBy(Transaction::amount));
        var byAmount2 = statement2.stream().collect(Collectors.groupingBy(Transaction::amount));

        var valuesOk = new HashSet<String>();
        var result = new ArrayList<DatedResult>();

        byAmount1.forEach((amount, transactions1) -> {
            var transactions2 = byAmount2.get(amount);
            if (transactions2 != null && transactions2.size() == transactions1.size()) {
                valuesOk.add(amount);
            } else if (transactions2 != null) {
                var earliestDate = Stream.concat(transactions1.stream(), transactions2.stream())
                    .map(Transaction::date)
                    .min(Comparator.naturalOrder())
                    .orElseThrow();
                result.add(new DatedResult(earliestDate, String.format(
                    "%s - %s - Found in both files with different counts (Bradesco: %d, Organizze: %d)",
                    format(earliestDate), amount, transactions1.size(), transactions2.size())));
            } else {
                transactions1.forEach(t -> result.add(new DatedResult(t.date(),
                    String.format("%s - %s - Found only in Bradesco", format(t.date()), t.amount()))));
            }
        });

        byAmount2.forEach((amount, transactions2) -> {
            if (!valuesOk.contains(amount) && !byAmount1.containsKey(amount)) {
                transactions2.forEach(t -> result.add(new DatedResult(t.date(),
                    String.format("%s - %s - Found only in Organizze", format(t.date()), t.amount()))));
            }
        });

        return result.stream()
            .sorted(Comparator.comparing(DatedResult::date))
            .map(DatedResult::message)
            .collect(Collectors.toList());
    }
}
