package br.com.iamflaviops.creditcardpaymentsmatch;

import br.com.iamflaviops.creditcardpaymentsmatch.correction.CorrectionPlan;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionPlanner;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionRunner;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderBradesco;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderOrganizze;
import br.com.iamflaviops.creditcardpaymentsmatch.matcher.StatementsMatcher;
import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiProperties;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInteractiveSelector;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceExpanded;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeStatementMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class CreditCardPaymentsMatchApplicationRunnerTests {

    @Test
    void commandLineRunnerWithFileSourceShouldUseOrganizzeFileFallback() throws Exception {
        var bradescoReader = mock(StatementFileReaderBradesco.class);
        var organizzeReader = mock(StatementFileReaderOrganizze.class);
        var properties = mock(OrganizzeApiProperties.class);
        var selector = mock(OrganizzeInteractiveSelector.class);
        var mapper = mock(OrganizzeStatementMapper.class);
        var planner = mock(OrganizzeCorrectionPlanner.class);
        var correctionRunner = mock(OrganizzeCorrectionRunner.class);
        var matcher = mock(StatementsMatcher.class);

        var bradescoTx = List.of(new Transaction(MonthDay.of(12, 1), "10,00"));
        var organizzeTx = List.of(new Transaction(MonthDay.of(12, 1), "10,00"));
        when(bradescoReader.read(Paths.get("src", "main", "resources", "bradesco.txt"))).thenReturn(bradescoTx);
        when(organizzeReader.read(Paths.get("src", "main", "resources", "organizze.txt"))).thenReturn(organizzeTx);
        when(matcher.matchStatements(bradescoTx, organizzeTx)).thenReturn(List.of());

        var app = new CreditCardPaymentsMatchApplication(
            bradescoReader, organizzeReader, properties, selector, mapper, planner, correctionRunner, matcher, "file"
        );

        app.commandLineRunner().run();

        verify(organizzeReader).read(Paths.get("src", "main", "resources", "organizze.txt"));
        verify(bradescoReader).read(Paths.get("src", "main", "resources", "bradesco.txt"));
        verify(matcher).matchStatements(bradescoTx, organizzeTx);
        verifyNoInteractions(properties, selector, mapper, planner, correctionRunner);
    }

    @Test
    void commandLineRunnerWithApiSourceShouldSelectInvoiceMatchAndRunCorrectionPlanner() throws Exception {
        var bradescoReader = mock(StatementFileReaderBradesco.class);
        var organizzeReader = mock(StatementFileReaderOrganizze.class);
        var properties = mock(OrganizzeApiProperties.class);
        var selector = mock(OrganizzeInteractiveSelector.class);
        var mapper = mock(OrganizzeStatementMapper.class);
        var planner = mock(OrganizzeCorrectionPlanner.class);
        var correctionRunner = mock(OrganizzeCorrectionRunner.class);
        var matcher = mock(StatementsMatcher.class);

        var invoice = new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            -1000, 0, -1000, 42, List.of(), List.of()
        );
        var bradescoEntries = List.of(new BradescoEntry(MonthDay.of(12, 1), "10,00", 1000L, "CAFÉ", null, null));
        var bradescoTx = List.of(new Transaction(MonthDay.of(12, 1), "10,00"));
        var organizzeTx = List.of(new Transaction(MonthDay.of(12, 1), "10,00"));
        var plan = new CorrectionPlan(42, 323, LocalDate.of(2026, 12, 25), 1000L, 1000L, 0L, List.of());

        when(selector.selectInvoice()).thenReturn(invoice);
        when(bradescoReader.readDetailed(Paths.get("src", "main", "resources", "bradesco.txt")))
            .thenReturn(bradescoEntries);
        when(mapper.toTransactions(invoice)).thenReturn(organizzeTx);
        when(matcher.matchStatements(bradescoTx, organizzeTx)).thenReturn(List.of());
        when(planner.plan(bradescoEntries, invoice)).thenReturn(plan);

        var app = new CreditCardPaymentsMatchApplication(
            bradescoReader, organizzeReader, properties, selector, mapper, planner, correctionRunner, matcher, "api"
        );

        app.commandLineRunner().run();

        verify(properties).validate();
        verify(selector).selectInvoice();
        verify(bradescoReader).readDetailed(Paths.get("src", "main", "resources", "bradesco.txt"));
        verify(mapper).toTransactions(invoice);
        verify(matcher).matchStatements(bradescoTx, organizzeTx);
        verify(planner).plan(bradescoEntries, invoice);
        verify(correctionRunner).proposeAndApply(plan, invoice.transactions());
        verifyNoInteractions(organizzeReader);
    }

    @Test
    void commandLineRunnerWithInvalidSourceShouldThrowIllegalArgumentException() {
        var app = new CreditCardPaymentsMatchApplication(
            mock(StatementFileReaderBradesco.class),
            mock(StatementFileReaderOrganizze.class),
            mock(OrganizzeApiProperties.class),
            mock(OrganizzeInteractiveSelector.class),
            mock(OrganizzeStatementMapper.class),
            mock(OrganizzeCorrectionPlanner.class),
            mock(OrganizzeCorrectionRunner.class),
            mock(StatementsMatcher.class),
            "unknown"
        );

        var ex = assertThrows(IllegalArgumentException.class, () -> app.commandLineRunner().run());
        assertTrue(ex.getMessage().contains("unknown"));
    }

    @Test
    void commandLineRunnerWithApiSourceShouldLogWhenInvoiceTransactionsAreNull() throws Exception {
        var bradescoReader = mock(StatementFileReaderBradesco.class);
        var properties = mock(OrganizzeApiProperties.class);
        var selector = mock(OrganizzeInteractiveSelector.class);
        var mapper = mock(OrganizzeStatementMapper.class);
        var planner = mock(OrganizzeCorrectionPlanner.class);
        var correctionRunner = mock(OrganizzeCorrectionRunner.class);
        var matcher = mock(StatementsMatcher.class);

        var invoice = new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            0, 0, 0, 42, null, null
        );
        var plan = new CorrectionPlan(42, 323, LocalDate.of(2026, 12, 25), 0L, 0L, 0L, List.of());

        when(selector.selectInvoice()).thenReturn(invoice);
        when(bradescoReader.readDetailed(any())).thenReturn(List.of());
        when(mapper.toTransactions(invoice)).thenReturn(List.of());
        when(matcher.matchStatements(List.of(), List.of())).thenReturn(List.of());
        when(planner.plan(List.of(), invoice)).thenReturn(plan);

        var app = new CreditCardPaymentsMatchApplication(
            bradescoReader,
            mock(StatementFileReaderOrganizze.class),
            properties,
            selector,
            mapper,
            planner,
            correctionRunner,
            matcher,
            "API"
        );

        app.commandLineRunner().run();

        verify(correctionRunner).proposeAndApply(plan, invoice.transactions());
    }
}
