package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;

@Component
public class OrganizzeInteractiveSelector {

    private static final int MAX_INVOICE_OPTIONS = 6;
    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM");

    private final OrganizzeApiClient apiClient;
    private final OrganizzeApiProperties properties;
    private final BufferedReader input;
    private final PrintStream output;
    private final Clock clock;

    @Autowired
    public OrganizzeInteractiveSelector(
            OrganizzeApiClient apiClient,
            OrganizzeApiProperties properties,
            @Qualifier("terminalReader") BufferedReader input) {
        this(
            apiClient,
            properties,
            input,
            System.out,
            Clock.systemDefaultZone()
        );
    }

    OrganizzeInteractiveSelector(
            OrganizzeApiClient apiClient,
            OrganizzeApiProperties properties,
            BufferedReader input,
            PrintStream output,
            Clock clock) {
        this.apiClient = apiClient;
        this.properties = properties;
        this.input = input;
        this.output = output;
        this.clock = clock;
    }

    public OrganizzeInvoiceExpanded selectInvoice() {
        var card = selectCreditCard();
        var invoice = selectInvoiceForCard(card);
        return apiClient.getInvoice(card.id(), invoice.id());
    }

    private OrganizzeCreditCard selectCreditCard() {
        var activeCards = apiClient.listCreditCards().stream()
            .filter(card -> !card.archived())
            .sorted(Comparator.comparing(OrganizzeCreditCard::name, String.CASE_INSENSITIVE_ORDER))
            .toList();

        if (activeCards.isEmpty()) {
            throw new OrganizzeApiException("No active credit cards found in Organizze.");
        }

        if (activeCards.size() == 1) {
            var card = activeCards.get(0);
            output.printf("Cartão selecionado automaticamente: %s (fech. dia %02d, venc. dia %02d)%n",
                card.name(), card.closingDay(), card.dueDay());
            return card;
        }

        output.println("Selecione o cartão de crédito:");
        for (int i = 0; i < activeCards.size(); i++) {
            var card = activeCards.get(i);
            output.printf("  %d) %s (fech. dia %02d, venc. dia %02d)%n",
                i + 1, card.name(), card.closingDay(), card.dueDay());
        }

        int index = readSelection(activeCards.size());
        return activeCards.get(index);
    }

    private OrganizzeInvoice selectInvoiceForCard(OrganizzeCreditCard card) {
        var today = LocalDate.now(clock);
        var startDate = today.minusMonths(properties.getInvoiceLookbackMonths()).withDayOfMonth(1);
        var endDate = today.plusMonths(properties.getInvoiceLookaheadMonths());
        endDate = endDate.withDayOfMonth(endDate.lengthOfMonth());

        List<OrganizzeInvoice> invoices = apiClient.listInvoices(card.id(), startDate, endDate).stream()
            .filter(invoice -> invoice.closingDate() != null && invoice.closingDate().isBefore(today))
            .sorted(Comparator.comparing(OrganizzeInvoice::date, Comparator.nullsLast(Comparator.reverseOrder())))
            .limit(MAX_INVOICE_OPTIONS)
            .toList();

        if (invoices.isEmpty()) {
            throw new OrganizzeApiException(
                String.format("No closed invoices found for credit card '%s' between %s and %s.",
                    card.name(), startDate, endDate)
            );
        }

        output.println();
        output.printf("Selecione a fatura (%s):%n", card.name());
        for (int i = 0; i < invoices.size(); i++) {
            var invoice = invoices.get(i);
            output.printf("  %d) %s%n", i + 1, formatInvoice(invoice));
        }

        int index = readSelection(invoices.size());
        return invoices.get(index);
    }

    private String formatInvoice(OrganizzeInvoice invoice) {
        var monthLabel = invoice.date() != null ? invoice.date().format(MONTH_YEAR) : "N/A";
        var dueLabel = invoice.date() != null ? invoice.date().format(FULL_DATE) : "N/A";
        var periodLabel = (invoice.startingDate() != null && invoice.closingDate() != null)
            ? String.format(" (%s a %s)",
                invoice.startingDate().format(DAY_MONTH),
                invoice.closingDate().format(DAY_MONTH))
            : "";
        var amountLabel = OrganizzeStatementMapper.formatCents(invoice.amountCents());
        return String.format("%s — venc. %s%s — R$ %s", monthLabel, dueLabel, periodLabel, amountLabel);
    }

    private int readSelection(int maxOptions) {
        while (true) {
            output.print("> ");
            output.flush();

            final String line;
            try {
                line = input.readLine();
            } catch (IOException e) {
                throw new OrganizzeApiException("Failed to read selection from terminal.", e);
            }

            if (line == null) {
                throw new OrganizzeApiException("Input stream closed before a selection was made.");
            }

            var trimmed = line.trim();
            try {
                int choice = Integer.parseInt(trimmed);
                if (choice >= 1 && choice <= maxOptions) {
                    return choice - 1;
                }
            } catch (NumberFormatException ignored) {
                // Re-prompt below
            }

            output.printf("Opção inválida. Informe um número entre 1 e %d.%n", maxOptions);
        }
    }
}
