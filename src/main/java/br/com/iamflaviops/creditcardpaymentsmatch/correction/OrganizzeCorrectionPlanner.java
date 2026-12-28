package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceExpanded;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.MonthDay;
import java.time.Year;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Component
public class OrganizzeCorrectionPlanner {

    private record ResolvedBradescoEntry(LocalDate date, BradescoEntry entry) {
    }

    private record CandidatePair(int bradescoIdx, int organizzeIdx, long absDaysDiff) {
    }

    public CorrectionPlan plan(List<BradescoEntry> bradescoEntries, OrganizzeInvoiceExpanded invoice) {
        var referenceDate = invoice.closingDate() != null ? invoice.closingDate() : invoice.date();
        var resolvedBradesco = bradescoEntries.stream()
            .map(entry -> new ResolvedBradescoEntry(resolveDate(entry.date(), referenceDate), entry))
            .toList();

        var invoiceTransactions = invoice.transactions() == null
            ? List.<OrganizzeInvoiceTransaction>of()
            : invoice.transactions();

        var organizzeExpenses = invoiceTransactions.stream()
            .filter(tx -> tx.amountCents() < 0)
            .toList();

        long organizzeCreditsCents = invoiceTransactions.stream()
            .filter(tx -> tx.amountCents() > 0)
            .mapToLong(OrganizzeInvoiceTransaction::amountCents)
            .sum();

        long bradescoTotalCents = resolvedBradesco.stream()
            .mapToLong(r -> r.entry().amountCents())
            .sum();

        long organizzeTotalCents = organizzeExpenses.stream()
            .mapToLong(tx -> Math.abs(tx.amountCents()))
            .sum();

        Map<Long, List<ResolvedBradescoEntry>> bradescoByAmount = resolvedBradesco.stream()
            .collect(Collectors.groupingBy(r -> r.entry().amountCents()));

        Map<Long, List<OrganizzeInvoiceTransaction>> organizzeByAmount = organizzeExpenses.stream()
            .collect(Collectors.groupingBy(tx -> Math.abs(tx.amountCents())));

        Set<Long> allAmounts = new TreeSet<>();
        allAmounts.addAll(bradescoByAmount.keySet());
        allAmounts.addAll(organizzeByAmount.keySet());

        var actions = new ArrayList<CorrectionAction>();

        for (long amountCents : allAmounts) {
            var bList = bradescoByAmount.getOrDefault(amountCents, List.of());
            var oList = organizzeByAmount.getOrDefault(amountCents, List.of());

            var matchedBradesco = new HashSet<Integer>();
            var matchedOrganizze = new HashSet<Integer>();

            if (!bList.isEmpty() && !oList.isEmpty()) {
                var pairs = new ArrayList<CandidatePair>();
                for (int bi = 0; bi < bList.size(); bi++) {
                    for (int oi = 0; oi < oList.size(); oi++) {
                        long days = Math.abs(ChronoUnit.DAYS.between(bList.get(bi).date(), oList.get(oi).date()));
                        pairs.add(new CandidatePair(bi, oi, days));
                    }
                }
                pairs.sort(Comparator.comparingLong(CandidatePair::absDaysDiff)
                    .thenComparingInt(CandidatePair::bradescoIdx)
                    .thenComparingInt(CandidatePair::organizzeIdx));

                for (var pair : pairs) {
                    if (matchedBradesco.contains(pair.bradescoIdx()) || matchedOrganizze.contains(pair.organizzeIdx())) {
                        continue;
                    }
                    matchedBradesco.add(pair.bradescoIdx());
                    matchedOrganizze.add(pair.organizzeIdx());
                }
            }

            for (int bi = 0; bi < bList.size(); bi++) {
                if (!matchedBradesco.contains(bi)) {
                    var resolved = bList.get(bi);
                    actions.add(new CorrectionAction.CreateAction(
                        resolved.date(),
                        resolved.entry().amountCents(),
                        resolved.entry().description(),
                        buildNotes(resolved.entry()),
                        invoice.creditCardId(),
                        invoice.id()
                    ));
                }
            }

            for (int oi = 0; oi < oList.size(); oi++) {
                if (!matchedOrganizze.contains(oi)) {
                    actions.add(new CorrectionAction.DeleteAction(oList.get(oi)));
                }
            }
        }

        actions.sort(Comparator.comparing(CorrectionAction::date)
            .thenComparingInt(a -> a instanceof CorrectionAction.CreateAction ? 0 : 1));

        return new CorrectionPlan(
            invoice.creditCardId(),
            invoice.id(),
            invoice.date(),
            bradescoTotalCents,
            organizzeTotalCents,
            organizzeCreditsCents,
            List.copyOf(actions)
        );
    }

    static LocalDate resolveDate(MonthDay monthDay, LocalDate referenceDate) {
        int year = referenceDate.getYear();
        if (monthDay.getMonthValue() == 2 && monthDay.getDayOfMonth() == 29) {
            while (!Year.isLeap(year) || monthDay.atYear(year).isAfter(referenceDate)) {
                year--;
            }
            return monthDay.atYear(year);
        }
        var candidate = monthDay.atYear(year);
        return candidate.isAfter(referenceDate) ? monthDay.atYear(year - 1) : candidate;
    }

    private static String buildNotes(BradescoEntry entry) {
        if (entry.installment() != null && entry.totalInstallments() != null) {
            return String.format(
                "Parcela %02d/%02d - Criado via conciliação Bradesco",
                entry.installment(),
                entry.totalInstallments()
            );
        }
        return "Criado via conciliação Bradesco";
    }
}
