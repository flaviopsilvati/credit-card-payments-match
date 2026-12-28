package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceExpanded;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OrganizzeCorrectionPlannerTests {

    private final OrganizzeCorrectionPlanner planner = new OrganizzeCorrectionPlanner();

    @Test
    void planShouldBeEmptyWhenStatementsMatch() {
        var bradesco = List.of(
            new BradescoEntry(MonthDay.of(12, 10), "50,00", 5000L, "UBER", null, null),
            new BradescoEntry(MonthDay.of(11, 20), "100,00", 10000L, "MERCADO", null, null)
        );
        var invoice = new OrganizzeInvoiceExpanded(
            323,
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 11, 15),
            LocalDate.of(2026, 12, 14),
            -15000,
            0,
            -15000,
            42,
            List.of(
                new OrganizzeInvoiceTransaction(1, "Uber", LocalDate.of(2026, 12, 11), true, -5000, 1, 1, false),
                new OrganizzeInvoiceTransaction(2, "Mercado", LocalDate.of(2026, 11, 20), true, -10000, 1, 1, false)
            ),
            List.of()
        );

        var plan = planner.plan(bradesco, invoice);

        assertTrue(plan.isEmpty());
        assertEquals(0L, plan.currentDiffCents());
        assertEquals(0L, plan.projectedDiffCents());
    }

    @Test
    void planShouldPairDuplicateAmountsByClosestDateAndPreserveTotalInvariant() {
        var bradesco = List.of(
            new BradescoEntry(MonthDay.of(12, 1), "100,00", 10000L, "LOJA A", null, null),
            new BradescoEntry(MonthDay.of(12, 10), "100,00", 10000L, "LOJA B", 2, 6),
            new BradescoEntry(MonthDay.of(12, 13), "50,00", 5000L, "99", null, null)
        );
        var invoice = new OrganizzeInvoiceExpanded(
            323,
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 11, 15),
            LocalDate.of(2026, 12, 14),
            -12000,
            0,
            -12000,
            42,
            List.of(
                new OrganizzeInvoiceTransaction(1, "Loja A", LocalDate.of(2026, 12, 2), true, -10000, 1, 1, false),
                new OrganizzeInvoiceTransaction(2, "Extra", LocalDate.of(2026, 12, 5), true, -2000, 1, 1, false),
                new OrganizzeInvoiceTransaction(3, "Estorno", LocalDate.of(2026, 12, 6), true, 1500, 1, 1, false)
            ),
            List.of()
        );

        var plan = planner.plan(bradesco, invoice);

        assertEquals(25000L, plan.bradescoTotalCents());
        assertEquals(12000L, plan.organizzeTotalCents());
        assertEquals(1500L, plan.organizzeCreditsCents());
        assertEquals(13000L, plan.currentDiffCents());
        assertEquals(25000L, plan.projectedOrganizzeTotalCents());
        assertEquals(0L, plan.projectedDiffCents());

        assertEquals(3, plan.actions().size());
        var deleteExtra = assertInstanceOf(CorrectionAction.DeleteAction.class, plan.actions().get(0));
        assertEquals(2L, deleteExtra.existing().id());

        var createLojaB = assertInstanceOf(CorrectionAction.CreateAction.class, plan.actions().get(1));
        assertEquals(LocalDate.of(2026, 12, 10), createLojaB.date());
        assertEquals("LOJA B", createLojaB.description());
        assertTrue(createLojaB.notes().contains("Parcela 02/06"));
        assertEquals(323L, createLojaB.invoiceId());

        var create99 = assertInstanceOf(CorrectionAction.CreateAction.class, plan.actions().get(2));
        assertEquals(LocalDate.of(2026, 12, 13), create99.date());
        assertEquals("99", create99.description());
    }

    @Test
    void resolveDateShouldHandleYearBoundaryAndOlderInstallments() {
        var janClosing = LocalDate.of(2027, 1, 14);
        assertEquals(LocalDate.of(2027, 1, 5), OrganizzeCorrectionPlanner.resolveDate(MonthDay.of(1, 5), janClosing));
        assertEquals(LocalDate.of(2026, 12, 20), OrganizzeCorrectionPlanner.resolveDate(MonthDay.of(12, 20), janClosing));
        assertEquals(LocalDate.of(2026, 10, 13), OrganizzeCorrectionPlanner.resolveDate(MonthDay.of(10, 13), janClosing));
    }

    @Test
    void resolveDateShouldHandleLeapDaySafely() {
        assertEquals(LocalDate.of(2024, 2, 29),
            OrganizzeCorrectionPlanner.resolveDate(MonthDay.of(2, 29), LocalDate.of(2026, 3, 14)));
    }
}
