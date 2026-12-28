package br.com.iamflaviops.creditcardpaymentsmatch.gemini;

import br.com.iamflaviops.creditcardpaymentsmatch.correction.CorrectionAction;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.CorrectionPlan;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeCategory;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeStatementMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class OrganizzeCorrectionEnricher {

    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final int MAX_EXAMPLES = 25;
    static final int MAX_LAST_PAID_EXAMPLES = 40;
    private static final int MAX_DESCRIPTION_LENGTH = 100;

    private static final Map<String, Object> RESPONSE_SCHEMA = Map.of(
        "type", "OBJECT",
        "properties", Map.of(
            "createSuggestions", Map.of(
                "type", "ARRAY",
                "items", Map.of(
                    "type", "OBJECT",
                    "properties", Map.of(
                        "actionIndex", Map.of("type", "INTEGER"),
                        "suggestedDescription", Map.of("type", "STRING"),
                        "suggestedCategoryId", Map.of("type", "INTEGER", "nullable", true),
                        "reason", Map.of("type", "STRING")
                    ),
                    "required", List.of("actionIndex", "suggestedDescription")
                )
            ),
            "hints", Map.of(
                "type", "ARRAY",
                "items", Map.of("type", "STRING")
            )
        ),
        "required", List.of("createSuggestions", "hints")
    );

    private record GeminiPayload(List<GeminiCreateSuggestion> createSuggestions, List<String> hints) {
    }

    private record GeminiCreateSuggestion(
        Integer actionIndex,
        String suggestedDescription,
        Long suggestedCategoryId,
        String reason
    ) {
    }

    private final Logger logger = LoggerFactory.getLogger(OrganizzeCorrectionEnricher.class);

    private final GeminiApiProperties properties;
    private final GeminiClient geminiClient;
    private final ObjectMapper objectMapper;

    public OrganizzeCorrectionEnricher(
            GeminiApiProperties properties,
            GeminiClient geminiClient,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.geminiClient = geminiClient;
        this.objectMapper = objectMapper;
    }

    public boolean isEnabled() {
        return properties.isConfigured();
    }

    public CorrectionSuggestions enrich(
            CorrectionPlan plan,
            List<OrganizzeCategory> categories,
            List<OrganizzeInvoiceTransaction> invoiceTransactions) {
        return enrich(plan, categories, invoiceTransactions, List.of());
    }

    public CorrectionSuggestions enrich(
            CorrectionPlan plan,
            List<OrganizzeCategory> categories,
            List<OrganizzeInvoiceTransaction> invoiceTransactions,
            List<OrganizzeInvoiceTransaction> lastPaidInvoiceTransactions) {
        if (!properties.isConfigured() || plan == null || plan.isEmpty()) {
            return CorrectionSuggestions.empty();
        }

        try {
            var prompt = buildPrompt(plan, categories, invoiceTransactions, lastPaidInvoiceTransactions);
            var rawJson = geminiClient.generateStructuredJson(prompt, RESPONSE_SCHEMA);
            return parseAndValidate(rawJson, plan, categories);
        } catch (GeminiApiException e) {
            logger.warn("Gemini enrichment unavailable, continuing with deterministic plan: {}", e.getMessage());
            return CorrectionSuggestions.empty();
        } catch (RuntimeException e) {
            logger.warn("Unexpected error during Gemini enrichment, continuing with deterministic plan: {}", e.getMessage());
            return CorrectionSuggestions.empty();
        }
    }

    String buildPrompt(
            CorrectionPlan plan,
            List<OrganizzeCategory> categories,
            List<OrganizzeInvoiceTransaction> invoiceTransactions) {
        return buildPrompt(plan, categories, invoiceTransactions, List.of());
    }

    String buildPrompt(
            CorrectionPlan plan,
            List<OrganizzeCategory> categories,
            List<OrganizzeInvoiceTransaction> invoiceTransactions,
            List<OrganizzeInvoiceTransaction> lastPaidInvoiceTransactions) {
        var sb = new StringBuilder();
        sb.append("Você é um assistente de conciliação financeira pessoal para um usuário brasileiro do Organizze.\n");
        sb.append("Analise as ações determinísticas (CREATE e DELETE) abaixo para igualar a fatura do Bradesco ao Organizze.\n");
        sb.append("Regras obrigatórias:\n");
        sb.append("- NÃO altere valores, datas ou quantidades de ações.\n");
        sb.append("- Para cada ação CREATE, sugira uma descrição limpa e legível (removendo ruídos bancários como @@@@, códigos numéricos de loja, prefixos PG *) sem inventar estabelecimentos.\n");
        sb.append("- Para cada ação CREATE, escolha suggestedCategoryId APENAS dentre os IDs listados abaixo (ou null se não tiver certeza).\n");
        sb.append("- Em hints, inclua observações curtas em português sobre possíveis pares CREATE/DELETE (ex.: moeda estrangeira/IOF, arredondamento, assinatura recorrente/parcela).\n\n");

        sb.append("Ações do plano (use o índice exato em actionIndex):\n");
        for (int i = 0; i < plan.actions().size(); i++) {
            var action = plan.actions().get(i);
            if (action instanceof CorrectionAction.CreateAction create) {
                sb.append(String.format("  %d) CREATE | %s | R$ %s | %s",
                    i,
                    create.date().format(FULL_DATE),
                    OrganizzeStatementMapper.formatCents(create.amountCents()),
                    create.description()));
                if (create.notes() != null && create.notes().startsWith("Parcela ")) {
                    sb.append(" | ").append(create.notes().split(" - ")[0]);
                }
                sb.append('\n');
            } else if (action instanceof CorrectionAction.DeleteAction delete) {
                var tx = delete.existing();
                sb.append(String.format("  %d) DELETE | %s | R$ %s | %s",
                    i,
                    tx.date().format(FULL_DATE),
                    OrganizzeStatementMapper.formatCents(Math.abs(tx.amountCents())),
                    tx.description()));
                if (Boolean.TRUE.equals(tx.recurring())) {
                    sb.append(" | RECORRENTE");
                } else if (tx.totalInstallments() != null && tx.totalInstallments() > 1) {
                    int current = tx.installment() != null ? tx.installment() : 1;
                    sb.append(String.format(" | PARCELA %02d/%02d", current, tx.totalInstallments()));
                }
                sb.append('\n');
            }
        }

        sb.append("\nCategorias ativas de despesa no Organizze (id: nome):\n");
        if (categories == null || categories.isEmpty()) {
            sb.append("  (nenhuma categoria disponível)\n");
        } else {
            for (var category : categories) {
                sb.append(String.format("  %d: %s\n", category.id(), category.name()));
            }
        }

        var seenDescriptions = new HashSet<String>();
        var currentExamples = buildExamples(categories, invoiceTransactions, MAX_EXAMPLES, seenDescriptions);
        if (!currentExamples.isEmpty()) {
            sb.append("\nExemplos de lançamentos já categorizados nesta fatura (padrão do usuário):\n");
            currentExamples.forEach((description, categoryName) ->
                sb.append(String.format("  - %s -> %s\n", description, categoryName))
            );
        }

        var lastPaidExamples = buildExamples(categories, lastPaidInvoiceTransactions, MAX_LAST_PAID_EXAMPLES, seenDescriptions);
        if (!lastPaidExamples.isEmpty()) {
            sb.append("\nExemplos de lançamentos da última fatura paga no Organizze (referência de nomes e categorias):\n");
            lastPaidExamples.forEach((description, categoryName) ->
                sb.append(String.format("  - %s -> %s\n", description, categoryName))
            );
        }

        return sb.toString();
    }

    private Map<String, String> buildExamples(
            List<OrganizzeCategory> categories,
            List<OrganizzeInvoiceTransaction> invoiceTransactions,
            int maxExamples,
            Set<String> seenNormalizedDescriptions) {
        if (categories == null || categories.isEmpty() || invoiceTransactions == null || invoiceTransactions.isEmpty()) {
            return Map.of();
        }
        var categoryNames = categories.stream()
            .collect(Collectors.toMap(OrganizzeCategory::id, OrganizzeCategory::name, (a, b) -> a));

        var examples = new LinkedHashMap<String, String>();
        for (var tx : invoiceTransactions) {
            if (examples.size() >= maxExamples) {
                break;
            }
            if (tx.amountCents() < 0 && tx.categoryId() != null && tx.description() != null && !tx.description().isBlank()) {
                var catName = categoryNames.get(tx.categoryId());
                if (catName != null) {
                    var trimmed = tx.description().trim();
                    var normalized = trimmed.toLowerCase(Locale.ROOT);
                    if (seenNormalizedDescriptions.add(normalized)) {
                        examples.put(trimmed, catName);
                    }
                }
            }
        }
        return examples;
    }

    private CorrectionSuggestions parseAndValidate(
            String rawJson,
            CorrectionPlan plan,
            List<OrganizzeCategory> categories) {
        final GeminiPayload payload;
        try {
            payload = objectMapper.readValue(rawJson, GeminiPayload.class);
        } catch (IOException e) {
            throw new GeminiApiException("Failed to deserialize Gemini suggestions JSON", e);
        }

        var validCategoryIds = categories == null
            ? Map.<Long, OrganizzeCategory>of()
            : categories.stream().collect(Collectors.toMap(OrganizzeCategory::id, c -> c, (a, b) -> a));

        var byActionIndex = new HashMap<Integer, CorrectionSuggestions.CreateSuggestion>();
        if (payload.createSuggestions() != null) {
            for (var item : payload.createSuggestions()) {
                if (item == null || item.actionIndex() == null) {
                    continue;
                }
                int idx = item.actionIndex();
                if (idx < 0 || idx >= plan.actions().size()) {
                    continue;
                }
                if (!(plan.actions().get(idx) instanceof CorrectionAction.CreateAction)) {
                    continue;
                }

                var cleanDescription = sanitizeDescription(item.suggestedDescription());
                Long validatedCategoryId = (item.suggestedCategoryId() != null && validCategoryIds.containsKey(item.suggestedCategoryId()))
                    ? item.suggestedCategoryId()
                    : null;
                var reason = item.reason() == null || item.reason().isBlank() ? null : item.reason().trim();

                if (cleanDescription != null || validatedCategoryId != null || reason != null) {
                    byActionIndex.put(idx, new CorrectionSuggestions.CreateSuggestion(
                        cleanDescription, validatedCategoryId, reason
                    ));
                }
            }
        }

        var hints = new ArrayList<String>();
        if (payload.hints() != null) {
            for (var hint : payload.hints()) {
                if (hint != null && !hint.isBlank()) {
                    hints.add(hint.trim());
                }
            }
        }

        return new CorrectionSuggestions(Map.copyOf(byActionIndex), List.copyOf(hints));
    }

    private static String sanitizeDescription(String value) {
        if (value == null) {
            return null;
        }
        var trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > MAX_DESCRIPTION_LENGTH
            ? trimmed.substring(0, MAX_DESCRIPTION_LENGTH).trim()
            : trimmed;
    }
}
