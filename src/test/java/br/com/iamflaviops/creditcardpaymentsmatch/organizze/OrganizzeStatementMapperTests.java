package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import br.com.iamflaviops.creditcardpaymentsmatch.matcher.StatementsMatcher;
import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OrganizzeStatementMapperTests {

    private final OrganizzeStatementMapper mapper = new OrganizzeStatementMapper();

    @Test
    void formatCentsShouldFormatBrazilianAmountsWithoutSignOrCurrencySymbol() {
        assertEquals("0,05", OrganizzeStatementMapper.formatCents(-5));
        assertEquals("1,00", OrganizzeStatementMapper.formatCents(-100));
        assertEquals("27,90", OrganizzeStatementMapper.formatCents(-2790));
        assertEquals("100,00", OrganizzeStatementMapper.formatCents(-10000));
        assertEquals("1.234,56", OrganizzeStatementMapper.formatCents(-123456));
        assertEquals("1.234,56", OrganizzeStatementMapper.formatCents(123456));
    }

    @Test
    void toTransactionsShouldKeepOnlyExpensesAndIgnorePaymentsAndCredits() {
        var invoice = new OrganizzeInvoiceExpanded(
            100,
            LocalDate.of(2026, 12, 5),
            LocalDate.of(2026, 10, 25),
            LocalDate.of(2026, 11, 24),
            -126246,
            0,
            -126246,
            42,
            List.of(
                new OrganizzeInvoiceTransaction(1, "TV", LocalDate.of(2026, 11, 11), true, -2790, 1, 1, false),
                new OrganizzeInvoiceTransaction(2, "Estorno", LocalDate.of(2026, 11, 12), true, 1500, 1, 1, false),
                new OrganizzeInvoiceTransaction(3, "Notebook", LocalDate.of(2026, 10, 13), true, -123456, 6, 2, false)
            ),
            List.of(
                new OrganizzeInvoiceTransaction(4, "Pagamento", LocalDate.of(2026, 12, 5), true, 126246, 1, 1, false)
            )
        );

        var result = mapper.toTransactions(invoice);

        assertEquals(List.of(
            new Transaction(MonthDay.of(11, 11), "27,90"),
            new Transaction(MonthDay.of(10, 13), "1.234,56")
        ), result);
    }

    @Test
    void mappedTransactionsShouldMatchBradescoStatement() {
        var invoice = new OrganizzeInvoiceExpanded(
            100,
            LocalDate.of(2026, 12, 5),
            LocalDate.of(2026, 10, 25),
            LocalDate.of(2026, 11, 24),
            -126246,
            0,
            -126246,
            42,
            List.of(
                new OrganizzeInvoiceTransaction(1, "TV", LocalDate.of(2026, 11, 11), true, -2790, 1, 1, false),
                new OrganizzeInvoiceTransaction(2, "Notebook", LocalDate.of(2026, 10, 13), true, -123456, 6, 2, false)
            ),
            List.of()
        );

        var bradesco = List.of(
            new Transaction(MonthDay.of(10, 13), "1.234,56"),
            new Transaction(MonthDay.of(11, 11), "27,90")
        );

        var discrepancies = new StatementsMatcher().matchStatements(bradesco, mapper.toTransactions(invoice));
        assertTrue(discrepancies.isEmpty());
    }
}
