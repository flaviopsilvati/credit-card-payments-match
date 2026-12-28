package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class OrganizzeInteractiveSelectorTests {

    private static final Clock FIXED_CLOCK = Clock.fixed(
        Instant.parse("2026-12-23T12:00:00Z"),
        ZoneOffset.UTC
    );

    @Test
    void selectInvoiceShouldFilterArchivedCardsSortInvoicesDescendingAndReturnExpandedInvoice() {
        var apiClient = mock(OrganizzeApiClient.class);
        var properties = new OrganizzeApiProperties();
        properties.setInvoiceLookbackMonths(12);
        properties.setInvoiceLookaheadMonths(2);

        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(1, "Old Card", 10, 17, true, false),
            new OrganizzeCreditCard(2, "Nubank", 3, 10, false, false),
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));

        var start = LocalDate.of(2025, 12, 1);
        var end = LocalDate.of(2027, 2, 28);
        when(apiClient.listInvoices(3, start, end)).thenReturn(List.of(
            new OrganizzeInvoice(10, LocalDate.of(2026, 11, 5), LocalDate.of(2026, 9, 25), LocalDate.of(2026, 10, 24), 10000, 10000, 0, 3),
            new OrganizzeInvoice(11, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24), 345020, 0, 345020, 3)
        ));

        var expectedExpanded = new OrganizzeInvoiceExpanded(
            11,
            LocalDate.of(2026, 12, 5),
            LocalDate.of(2026, 10, 25),
            LocalDate.of(2026, 11, 24),
            345020,
            0,
            345020,
            3,
            List.of(),
            List.of()
        );
        when(apiClient.getInvoice(3, 11)).thenReturn(expectedExpanded);

        var outBytes = new ByteArrayOutputStream();
        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            properties,
            new BufferedReader(new StringReader("1\n1\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var selected = selector.selectInvoice();

        assertEquals(expectedExpanded, selected);
        verify(apiClient).getInvoice(3, 11);

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertFalse(output.contains("Old Card"));
        assertTrue(output.contains("1) Bradesco Visa (fech. dia 25, venc. dia 05)"));
        assertTrue(output.contains("2) Nubank (fech. dia 03, venc. dia 10)"));
        assertTrue(output.contains("1) 12/2026 — venc. 05/12/2026 (25/10 a 24/11) — R$ 3.450,20"));
    }

    @Test
    void selectInvoiceShouldRepromptOnInvalidInput() {
        var apiClient = mock(OrganizzeApiClient.class);
        var properties = new OrganizzeApiProperties();

        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));
        when(apiClient.listInvoices(3, LocalDate.of(2025, 12, 1), LocalDate.of(2027, 2, 28))).thenReturn(List.of(
            new OrganizzeInvoice(11, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24), 1000, 0, 1000, 3)
        ));
        var expanded = new OrganizzeInvoiceExpanded(
            11, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24),
            1000, 0, 1000, 3, List.of(), List.of()
        );
        when(apiClient.getInvoice(3, 11)).thenReturn(expanded);

        var outBytes = new ByteArrayOutputStream();
        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            properties,
            new BufferedReader(new StringReader("abc\n0\n9\n1\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var selected = selector.selectInvoice();

        assertEquals(expanded, selected);
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertFalse(output.contains("Selecione o cartão de crédito:"));
        assertTrue(output.contains("Cartão selecionado automaticamente: Bradesco Visa"));
        assertTrue(output.contains("Opção inválida. Informe um número entre 1 e 1."));
    }

    @Test
    void selectInvoiceShouldLimitOptionsToMostRecentSixInvoices() {
        var apiClient = mock(OrganizzeApiClient.class);
        var properties = new OrganizzeApiProperties();

        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));
        when(apiClient.listInvoices(3, LocalDate.of(2025, 12, 1), LocalDate.of(2027, 2, 28))).thenReturn(List.of(
            new OrganizzeInvoice(1, LocalDate.of(2026, 5, 5), LocalDate.of(2026, 3, 25), LocalDate.of(2026, 4, 24), 1000, 0, 1000, 3),
            new OrganizzeInvoice(2, LocalDate.of(2026, 6, 5), LocalDate.of(2026, 4, 25), LocalDate.of(2026, 5, 24), 2000, 0, 2000, 3),
            new OrganizzeInvoice(3, LocalDate.of(2026, 7, 5), LocalDate.of(2026, 5, 25), LocalDate.of(2026, 6, 24), 3000, 0, 3000, 3),
            new OrganizzeInvoice(4, LocalDate.of(2026, 8, 5), LocalDate.of(2026, 6, 25), LocalDate.of(2026, 7, 24), 4000, 0, 4000, 3),
            new OrganizzeInvoice(5, LocalDate.of(2026, 9, 5), LocalDate.of(2026, 7, 25), LocalDate.of(2026, 8, 24), 5000, 0, 5000, 3),
            new OrganizzeInvoice(6, LocalDate.of(2026, 10, 5), LocalDate.of(2026, 8, 25), LocalDate.of(2026, 9, 24), 6000, 0, 6000, 3),
            new OrganizzeInvoice(7, LocalDate.of(2026, 11, 5), LocalDate.of(2026, 9, 25), LocalDate.of(2026, 10, 24), 7000, 0, 7000, 3),
            new OrganizzeInvoice(8, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24), 8000, 0, 8000, 3)
        ));
        var expanded = new OrganizzeInvoiceExpanded(
            3, LocalDate.of(2026, 7, 5), LocalDate.of(2026, 5, 25), LocalDate.of(2026, 6, 24),
            3000, 0, 3000, 3, List.of(), List.of()
        );
        when(apiClient.getInvoice(3, 3)).thenReturn(expanded);

        var outBytes = new ByteArrayOutputStream();
        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            properties,
            new BufferedReader(new StringReader("7\n6\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var selected = selector.selectInvoice();

        assertEquals(expanded, selected);
        verify(apiClient).getInvoice(3, 3);
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("1) 12/2026"));
        assertTrue(output.contains("6) 07/2026"));
        assertFalse(output.contains("06/2026"));
        assertFalse(output.contains("05/2026"));
        assertTrue(output.contains("Opção inválida. Informe um número entre 1 e 6."));
    }

    @Test
    void selectInvoiceShouldShowOnlyClosedInvoices() {
        var apiClient = mock(OrganizzeApiClient.class);
        var properties = new OrganizzeApiProperties();

        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));
        when(apiClient.listInvoices(3, LocalDate.of(2025, 12, 1), LocalDate.of(2027, 2, 28))).thenReturn(List.of(
            new OrganizzeInvoice(1, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24), 1000, 0, 1000, 3),
            // Recently closed even though due date is next month
            new OrganizzeInvoice(2, LocalDate.of(2027, 1, 5), LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 22), 2000, 0, 2000, 3),
            // Closes today (still open)
            new OrganizzeInvoice(3, LocalDate.of(2027, 1, 10), LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 23), 3000, 0, 3000, 3),
            // Future closing date (open)
            new OrganizzeInvoice(4, LocalDate.of(2027, 2, 5), LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 24), 4000, 0, 4000, 3)
        ));
        var expanded = new OrganizzeInvoiceExpanded(
            2, LocalDate.of(2027, 1, 5), LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 22),
            2000, 0, 2000, 3, List.of(), List.of()
        );
        when(apiClient.getInvoice(3, 2)).thenReturn(expanded);

        var outBytes = new ByteArrayOutputStream();
        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            properties,
            new BufferedReader(new StringReader("1\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var selected = selector.selectInvoice();

        assertEquals(expanded, selected);
        verify(apiClient).getInvoice(3, 2);
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("1) 01/2027 — venc. 05/01/2027"));
        assertTrue(output.contains("2) 12/2026 — venc. 05/12/2026"));
        assertFalse(output.contains("10/01/2027"));
        assertFalse(output.contains("02/2027"));
    }

    @Test
    void selectInvoiceShouldThrowWhenNoActiveCardsExist() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(1, "Archived", 10, 17, true, false)
        ));

        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            new OrganizzeApiProperties(),
            new BufferedReader(new StringReader("")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var ex = assertThrows(OrganizzeApiException.class, selector::selectInvoice);
        assertTrue(ex.getMessage().contains("No active credit cards"));
    }

    @Test
    void selectInvoiceShouldThrowOnUnexpectedEof() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(2, "Nubank", 3, 10, false, false),
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));

        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            new OrganizzeApiProperties(),
            new BufferedReader(new StringReader("")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var ex = assertThrows(OrganizzeApiException.class, selector::selectInvoice);
        assertTrue(ex.getMessage().contains("Input stream closed"));
    }

    @Test
    void selectInvoiceShouldThrowWhenNoClosedInvoicesExist() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));
        when(apiClient.listInvoices(3, LocalDate.of(2025, 12, 1), LocalDate.of(2027, 2, 28))).thenReturn(List.of(
            new OrganizzeInvoice(1, LocalDate.of(2027, 1, 5), LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 23), 1000, 0, 1000, 3),
            new OrganizzeInvoice(2, LocalDate.of(2027, 2, 5), LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 24), 2000, 0, 2000, 3)
        ));

        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            new OrganizzeApiProperties(),
            new BufferedReader(new StringReader("1\n")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var ex = assertThrows(OrganizzeApiException.class, selector::selectInvoice);
        assertTrue(ex.getMessage().contains("No closed invoices"));
    }

    @Test
    void selectInvoiceShouldThrowOnUnexpectedEofDuringInvoiceSelection() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCreditCards()).thenReturn(List.of(
            new OrganizzeCreditCard(3, "Bradesco Visa", 25, 5, false, true)
        ));
        when(apiClient.listInvoices(3, LocalDate.of(2025, 12, 1), LocalDate.of(2027, 2, 28))).thenReturn(List.of(
            new OrganizzeInvoice(1, LocalDate.of(2026, 12, 5), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 24), 1000, 0, 1000, 3)
        ));

        var selector = new OrganizzeInteractiveSelector(
            apiClient,
            new OrganizzeApiProperties(),
            new BufferedReader(new StringReader("")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            FIXED_CLOCK
        );

        var ex = assertThrows(OrganizzeApiException.class, selector::selectInvoice);
        assertTrue(ex.getMessage().contains("Input stream closed"));
    }
}
