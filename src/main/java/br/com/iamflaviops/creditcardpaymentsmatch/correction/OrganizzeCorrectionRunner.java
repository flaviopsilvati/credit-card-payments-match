package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import br.com.iamflaviops.creditcardpaymentsmatch.gemini.CorrectionSuggestions;
import br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiClient;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiException;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiProperties;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeCategory;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoice;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceExpanded;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeReadOnlyException;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeStatementMapper;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeTransactionRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Component
public class OrganizzeCorrectionRunner {

    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private static final int DEFAULT_INVOICE_LOOKBACK_MONTHS = 12;

    private final OrganizzeApiClient apiClient;
    private final OrganizzeCorrectionEnricher enricher;
    private final int invoiceLookbackMonths;
    private final BufferedReader input;
    private final PrintStream output;

    @Autowired
    public OrganizzeCorrectionRunner(
            OrganizzeApiClient apiClient,
            OrganizzeApiProperties apiProperties,
            OrganizzeCorrectionEnricher enricher,
            @Qualifier("terminalReader") BufferedReader input) {
        this(apiClient, enricher, apiProperties.getInvoiceLookbackMonths(), input, System.out);
    }

    OrganizzeCorrectionRunner(OrganizzeApiClient apiClient, BufferedReader input, PrintStream output) {
        this(apiClient, null, DEFAULT_INVOICE_LOOKBACK_MONTHS, input, output);
    }

    OrganizzeCorrectionRunner(
            OrganizzeApiClient apiClient,
            OrganizzeCorrectionEnricher enricher,
            BufferedReader input,
            PrintStream output) {
        this(apiClient, enricher, DEFAULT_INVOICE_LOOKBACK_MONTHS, input, output);
    }

    OrganizzeCorrectionRunner(
            OrganizzeApiClient apiClient,
            OrganizzeCorrectionEnricher enricher,
            int invoiceLookbackMonths,
            BufferedReader input,
            PrintStream output) {
        this.apiClient = apiClient;
        this.enricher = enricher;
        this.invoiceLookbackMonths = invoiceLookbackMonths;
        this.input = input;
        this.output = output;
    }

    public void proposeAndApply(CorrectionPlan plan) {
        proposeAndApply(plan, List.of());
    }

    public void proposeAndApply(CorrectionPlan plan, List<OrganizzeInvoiceTransaction> invoiceTransactions) {
        if (plan.isEmpty()) {
            output.println();
            output.printf("Fatura %s já está conciliada! Total: R$ %s%n",
                formatMonthYear(plan), OrganizzeStatementMapper.formatCents(plan.bradescoTotalCents()));
            return;
        }

        List<OrganizzeCategory> categories = null;
        var suggestions = CorrectionSuggestions.empty();
        if (enricher != null && enricher.isEnabled()) {
            try {
                categories = loadSelectableCategories();
            } catch (OrganizzeApiException e) {
                output.printf("Aviso: não foi possível carregar categorias para sugestões do Gemini: %s%n", e.getMessage());
            }
            var lastPaidTransactions = loadLastPaidInvoiceTransactions(plan);
            output.println();
            try (var progress = TerminalProgressIndicator.start(output, "Analisando divergências com o Gemini")) {
                suggestions = enricher.enrich(
                    plan,
                    categories != null ? categories : List.of(),
                    invoiceTransactions,
                    lastPaidTransactions
                );
                progress.complete(suggestions.isEmpty() ? "sem sugestões" : "pronto");
            }
        }

        var categoryNames = buildCategoryNameMap(categories);
        printPlan(plan, suggestions, categoryNames);

        var mode = askAuthorizationMode();
        if (mode == 'n') {
            output.println("Operação cancelada. Nenhuma alteração foi feita no Organizze.");
            return;
        }

        int applied = 0;
        int skipped = 0;
        int failed = 0;

        for (int i = 0; i < plan.actions().size(); i++) {
            var action = plan.actions().get(i);
            var suggestion = suggestions.byActionIndex().get(i);

            if (mode == 'i') {
                output.println();
                output.printf("Ação %d/%d: %s%n", i + 1, plan.actions().size(), formatAction(action, suggestion, categoryNames));
                var choice = askItemDecision();
                if (choice == 'c') {
                    skipped += plan.actions().size() - i;
                    output.println("Restante das ações cancelado.");
                    break;
                }
                if (choice == 'p') {
                    skipped++;
                    continue;
                }
            }

            try {
                if (action instanceof CorrectionAction.CreateAction create) {
                    if (categories == null) {
                        categories = loadSelectableCategories();
                        categoryNames = buildCategoryNameMap(categories);
                    }
                    var targetDescription = resolveDescription(create, suggestion);
                    var targetNotes = resolveNotes(create, targetDescription);
                    var suggestedCategoryId = suggestion != null ? suggestion.suggestedCategoryId() : null;
                    var categoryId = askCategory(create, targetDescription, categories, suggestedCategoryId);
                    var created = apiClient.createTransaction(new OrganizzeTransactionRequest(
                        targetDescription,
                        create.date(),
                        -create.amountCents(),
                        categoryId,
                        targetNotes,
                        create.creditCardId(),
                        create.invoiceId()
                    ));
                    output.printf("  [OK] Criado #%d: %s (%s)%n",
                        created.id(), targetDescription, formatMoney(create.amountCents()));
                } else if (action instanceof CorrectionAction.DeleteAction delete) {
                    apiClient.deleteTransaction(delete.existing().id());
                    output.printf("  [OK] Excluído #%d: %s (%s)%n",
                        delete.existing().id(),
                        delete.existing().description(),
                        formatMoney(Math.abs(delete.existing().amountCents())));
                }
                applied++;
            } catch (OrganizzeReadOnlyException e) {
                failed++;
                output.printf("  [ERRO] %s%n", e.getMessage());
                output.println("Aplicação interrompida porque a API key é somente leitura.");
                break;
            } catch (OrganizzeApiException e) {
                failed++;
                output.printf("  [ERRO] Falha ao executar '%s': %s%n", formatAction(action, suggestion, categoryNames), e.getMessage());
            }
        }

        output.println();
        output.printf("Resumo: Aplicadas: %d | Ignoradas: %d | Falhas: %d%n", applied, skipped, failed);

        if (applied > 0) {
            revalidateInvoice(plan);
        }
    }

    private void printPlan(
            CorrectionPlan plan,
            CorrectionSuggestions suggestions,
            Map<Long, String> categoryNames) {
        output.println();
        output.printf("---------Plano de Correção (Fatura %s — venc. %s)---------%n",
            formatMonthYear(plan),
            plan.invoiceDueDate() != null ? plan.invoiceDueDate().format(FULL_DATE) : "N/A");
        output.printf("  Total Bradesco:             R$ %s%n", formatMoney(plan.bradescoTotalCents()));
        output.printf("  Total Organizze (atual):    R$ %s%n", formatMoney(plan.organizzeTotalCents()));
        output.printf("  Diferença atual:            %s%n", formatSignedMoney(plan.currentDiffCents()));
        output.printf("  Total projetado após plano: R$ %s (diferença: %s)%n",
            formatMoney(plan.projectedOrganizzeTotalCents()),
            formatSignedMoney(plan.projectedDiffCents()));

        if (plan.organizzeCreditsCents() > 0) {
            output.printf("  Aviso: há R$ %s em créditos/estornos na fatura do Organizze (não somados nas despesas).%n",
                formatMoney(plan.organizzeCreditsCents()));
        }

        output.println();
        output.println(suggestions.isEmpty() ? "Ações propostas:" : "Ações propostas (enriquecidas pelo Gemini):");
        for (int i = 0; i < plan.actions().size(); i++) {
            output.printf("  %d) %s%n", i + 1, formatAction(plan.actions().get(i), suggestions.byActionIndex().get(i), categoryNames));
        }

        if (!suggestions.hints().isEmpty()) {
            output.println();
            output.println("Observações do Gemini:");
            for (var hint : suggestions.hints()) {
                output.printf("  • %s%n", hint);
            }
        }
        output.println();
    }

    private String formatAction(
            CorrectionAction action,
            CorrectionSuggestions.CreateSuggestion suggestion,
            Map<Long, String> categoryNames) {
        if (action instanceof CorrectionAction.CreateAction create) {
            var displayDescription = resolveDescription(create, suggestion);
            var originalSuffix = !displayDescription.equals(create.description())
                ? String.format(" (original: %s)", create.description())
                : "";
            var categorySuffix = (suggestion != null && suggestion.suggestedCategoryId() != null && categoryNames.containsKey(suggestion.suggestedCategoryId()))
                ? String.format(" [cat. sugerida: %s]", categoryNames.get(suggestion.suggestedCategoryId()))
                : "";
            var notesSuffix = create.notes() != null && create.notes().startsWith("Parcela ")
                ? " [" + create.notes().split(" - ")[0] + "]"
                : "";
            return String.format("[CRIAR]   %s  R$ %10s  %s%s%s%s",
                create.date().format(FULL_DATE),
                formatMoney(create.amountCents()),
                displayDescription,
                originalSuffix,
                categorySuffix,
                notesSuffix);
        }
        var delete = (CorrectionAction.DeleteAction) action;
        var tx = delete.existing();
        return String.format("[EXCLUIR] %s  R$ %10s  %s (#%d)%s",
            tx.date().format(FULL_DATE),
            formatMoney(Math.abs(tx.amountCents())),
            tx.description(),
            tx.id(),
            seriesWarning(tx));
    }

    private static String resolveDescription(
            CorrectionAction.CreateAction create,
            CorrectionSuggestions.CreateSuggestion suggestion) {
        if (suggestion != null && suggestion.suggestedDescription() != null && !suggestion.suggestedDescription().isBlank()) {
            return suggestion.suggestedDescription();
        }
        return create.description();
    }

    private static String resolveNotes(CorrectionAction.CreateAction create, String targetDescription) {
        if (!targetDescription.equals(create.description())) {
            var base = create.notes() == null || create.notes().isBlank() ? "" : " | " + create.notes();
            return "Original Bradesco: " + create.description() + base;
        }
        return create.notes();
    }

    private static Map<Long, String> buildCategoryNameMap(List<OrganizzeCategory> categories) {
        if (categories == null || categories.isEmpty()) {
            return Map.of();
        }
        return categories.stream()
            .collect(Collectors.toMap(OrganizzeCategory::id, OrganizzeCategory::name, (a, b) -> a));
    }

    private String seriesWarning(OrganizzeInvoiceTransaction tx) {
        if (Boolean.TRUE.equals(tx.recurring())) {
            return " [RECORRENTE - apenas esta ocorrência]";
        }
        if (tx.totalInstallments() != null && tx.totalInstallments() > 1) {
            int current = tx.installment() != null ? tx.installment() : 1;
            return String.format(" [PARCELA %02d/%02d - apenas esta ocorrência]", current, tx.totalInstallments());
        }
        return "";
    }

    private char askAuthorizationMode() {
        output.println("Deseja aplicar este plano de correção no Organizze?");
        output.println("  [s] Aplicar todas as ações");
        output.println("  [i] Revisar uma a uma");
        output.println("  [n] Cancelar (não alterar nada)");

        while (true) {
            var line = readLineOrNull();
            if (line == null) {
                return 'n';
            }
            var normalized = line.trim().toLowerCase();
            if ("s".equals(normalized) || "i".equals(normalized) || "n".equals(normalized)) {
                return normalized.charAt(0);
            }
            output.println("Opção inválida. Informe 's', 'i' ou 'n'.");
        }
    }

    private char askItemDecision() {
        output.println("  [s] Aplicar  |  [p] Pular  |  [c] Cancelar restantes");
        while (true) {
            var line = readLineOrNull();
            if (line == null) {
                return 'c';
            }
            var normalized = line.trim().toLowerCase();
            if ("s".equals(normalized) || "p".equals(normalized) || "c".equals(normalized)) {
                return normalized.charAt(0);
            }
            output.println("Opção inválida. Informe 's', 'p' ou 'c'.");
        }
    }

    private List<OrganizzeInvoiceTransaction> loadLastPaidInvoiceTransactions(CorrectionPlan plan) {
        try {
            var referenceDate = plan.invoiceDueDate() != null ? plan.invoiceDueDate() : LocalDate.now();
            var startDate = referenceDate.minusMonths(invoiceLookbackMonths).withDayOfMonth(1);
            var endDate = referenceDate.withDayOfMonth(referenceDate.lengthOfMonth());

            var lastPaid = apiClient.listInvoices(plan.creditCardId(), startDate, endDate).stream()
                .filter(inv -> inv.id() != plan.invoiceId())
                .filter(inv -> inv.paymentAmountCents() > 0 && inv.balanceCents() <= 0)
                .sorted(Comparator.comparing(OrganizzeInvoice::date, Comparator.nullsLast(Comparator.reverseOrder())))
                .findFirst();

            if (lastPaid.isEmpty()) {
                return List.of();
            }

            var expanded = apiClient.getInvoice(plan.creditCardId(), lastPaid.get().id());
            return expanded.transactions() != null ? expanded.transactions() : List.of();
        } catch (OrganizzeApiException e) {
            output.printf("Aviso: não foi possível carregar a última fatura paga para sugestões do Gemini: %s%n", e.getMessage());
            return List.of();
        }
    }

    private List<OrganizzeCategory> loadSelectableCategories() {
        return apiClient.listCategories().stream()
            .filter(category -> !category.archived())
            .filter(category -> !"earnings".equalsIgnoreCase(category.kind()))
            .sorted(Comparator.comparing(OrganizzeCategory::name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    }

    private Long askCategory(
            CorrectionAction.CreateAction create,
            String displayDescription,
            List<OrganizzeCategory> categories,
            Long suggestedCategoryId) {
        output.println();
        output.printf("Selecione a categoria para: %s  R$ %s  %s%n",
            create.date().format(FULL_DATE),
            formatMoney(create.amountCents()),
            displayDescription);
        output.println("  0) Sem categoria");

        String suggestedName = null;
        for (int i = 0; i < categories.size(); i++) {
            var category = categories.get(i);
            boolean isSuggested = suggestedCategoryId != null && suggestedCategoryId.equals(category.id());
            if (isSuggested) {
                suggestedName = category.name();
            }
            output.printf("  %d) %s%s%n", i + 1, category.name(), isSuggested ? " [sugerida]" : "");
        }

        if (suggestedName != null) {
            output.printf("(Enter para aceitar sugestão: %s)%n", suggestedName);
        }

        while (true) {
            var line = readLineOrNull();
            if (line == null) {
                return suggestedName != null ? suggestedCategoryId : null;
            }
            var trimmed = line.trim();
            if (trimmed.isEmpty() && suggestedName != null) {
                return suggestedCategoryId;
            }
            try {
                int choice = Integer.parseInt(trimmed);
                if (choice == 0) {
                    return null;
                }
                if (choice >= 1 && choice <= categories.size()) {
                    return categories.get(choice - 1).id();
                }
            } catch (NumberFormatException ignored) {
                // Re-prompt below
            }
            output.printf("Opção inválida. Informe um número entre 0 e %d.%n", categories.size());
        }
    }

    private void revalidateInvoice(CorrectionPlan plan) {
        try {
            OrganizzeInvoiceExpanded updated = apiClient.getInvoice(plan.creditCardId(), plan.invoiceId());
            long updatedExpensesCents = updated.transactions() == null ? 0L : updated.transactions().stream()
                .filter(tx -> tx.amountCents() < 0)
                .mapToLong(tx -> Math.abs(tx.amountCents()))
                .sum();
            long remainingDiff = plan.bradescoTotalCents() - updatedExpensesCents;
            output.printf("Total Organizze (antes -> depois): R$ %s -> R$ %s (Bradesco: R$ %s | diferença: %s)%n",
                formatMoney(plan.organizzeTotalCents()),
                formatMoney(updatedExpensesCents),
                formatMoney(plan.bradescoTotalCents()),
                formatSignedMoney(remainingDiff));
        } catch (OrganizzeApiException e) {
            output.printf("Aviso: não foi possível reconsultar a fatura após as alterações: %s%n", e.getMessage());
        }
    }

    private String readLineOrNull() {
        output.print("> ");
        output.flush();
        try {
            return input.readLine();
        } catch (IOException e) {
            throw new OrganizzeApiException("Failed to read input from terminal.", e);
        }
    }

    private static String formatMonthYear(CorrectionPlan plan) {
        return plan.invoiceDueDate() != null ? plan.invoiceDueDate().format(MONTH_YEAR) : "N/A";
    }

    private static String formatMoney(long cents) {
        return OrganizzeStatementMapper.formatCents(cents);
    }

    private static String formatSignedMoney(long cents) {
        if (cents == 0) {
            return "R$ 0,00";
        }
        return (cents > 0 ? "+R$ " : "-R$ ") + OrganizzeStatementMapper.formatCents(cents);
    }
}
