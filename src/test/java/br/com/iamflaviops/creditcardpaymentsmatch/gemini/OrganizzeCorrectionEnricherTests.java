package br.com.iamflaviops.creditcardpaymentsmatch.gemini;

import br.com.iamflaviops.creditcardpaymentsmatch.correction.CorrectionAction;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.CorrectionPlan;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeCategory;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class OrganizzeCorrectionEnricherTests {

    private static CorrectionPlan samplePlan() {
        var existing = new OrganizzeInvoiceTransaction(
            77, "Spotify", LocalDate.of(2026, 12, 10), true, -2190, 1, 1, true, 10L
        );
        return new CorrectionPlan(
            42,
            323,
            LocalDate.of(2026, 12, 25),
            5000L,
            2190L,
            0L,
            List.of(
                new CorrectionAction.CreateAction(
                    LocalDate.of(2026, 12, 13), 5000L, "MINUTO PA 0707@@@@@@@@",
                    "Criado via conciliação Bradesco", 42, 323
                ),
                new CorrectionAction.DeleteAction(existing)
            )
        );
    }

    private static GeminiApiProperties enabledProperties() {
        var properties = new GeminiApiProperties();
        properties.setEnabled(true);
        properties.setKey("gemini-secret");
        properties.setModel("gemini-helium");
        return properties;
    }

    @Test
    void enrichShouldReturnEmptyWithoutCallingClientWhenDisabledOrUnconfigured() {
        var client = mock(GeminiClient.class);
        var enricher = new OrganizzeCorrectionEnricher(new GeminiApiProperties(), client, new ObjectMapper());

        var result = enricher.enrich(samplePlan(), List.of(), List.of());

        assertTrue(result.isEmpty());
        verifyNoInteractions(client);
    }

    @Test
    void enrichShouldParseValidSuggestionsIncludeExamplesAndDiscardHallucinatedIds() {
        var client = mock(GeminiClient.class);
        when(client.generateStructuredJson(anyString(), anyMap())).thenReturn("""
            {
              "createSuggestions": [
                {
                  "actionIndex": 0,
                  "suggestedDescription": "Minuto Pão de Açúcar",
                  "suggestedCategoryId": 10,
                  "reason": "Mercado"
                },
                {
                  "actionIndex": 1,
                  "suggestedDescription": "Ignorar DELETE",
                  "suggestedCategoryId": 10
                },
                {
                  "actionIndex": 99,
                  "suggestedDescription": "Fora do intervalo"
                }
              ],
              "hints": [
                "Verifique se a assinatura do Spotify foi reajustada.",
                "   "
              ]
            }
            """);

        var categories = List.of(
            new OrganizzeCategory(10, "Mercado", "expenses", false),
            new OrganizzeCategory(20, "Transporte", "expenses", false)
        );
        var existingTransactions = List.of(
            new OrganizzeInvoiceTransaction(1, "Carrefour", LocalDate.of(2026, 12, 1), true, -10000, 1, 1, false, 10L)
        );

        var enricher = new OrganizzeCorrectionEnricher(enabledProperties(), client, new ObjectMapper());
        var result = enricher.enrich(samplePlan(), categories, existingTransactions);

        var promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(client).generateStructuredJson(promptCaptor.capture(), anyMap());
        assertTrue(promptCaptor.getValue().contains("Carrefour -> Mercado"));
        assertTrue(promptCaptor.getValue().contains("10: Mercado"));

        assertEquals(1, result.byActionIndex().size());
        var s = result.byActionIndex().get(0);
        assertEquals("Minuto Pão de Açúcar", s.suggestedDescription());
        assertEquals(10L, s.suggestedCategoryId());
        assertEquals(List.of("Verifique se a assinatura do Spotify foi reajustada."), result.hints());
    }

    @Test
    void enrichShouldDiscardUnknownCategoryIdAndBlankDescription() {
        var client = mock(GeminiClient.class);
        when(client.generateStructuredJson(anyString(), anyMap())).thenReturn("""
            {
              "createSuggestions": [
                {
                  "actionIndex": 0,
                  "suggestedDescription": "   ",
                  "suggestedCategoryId": 999,
                  "reason": "incerteza"
                }
              ],
              "hints": []
            }
            """);

        var categories = List.of(new OrganizzeCategory(10, "Mercado", "expenses", false));
        var enricher = new OrganizzeCorrectionEnricher(enabledProperties(), client, new ObjectMapper());

        var result = enricher.enrich(samplePlan(), categories, List.of());

        var s = result.byActionIndex().get(0);
        assertNull(s.suggestedDescription());
        assertNull(s.suggestedCategoryId());
        assertEquals("incerteza", s.reason());
    }

    @Test
    void enrichShouldFallbackGracefullyOnGeminiErrorOrMalformedJson() {
        var client = mock(GeminiClient.class);
        when(client.generateStructuredJson(anyString(), anyMap()))
            .thenThrow(new GeminiApiException("HTTP 503"));

        var enricher = new OrganizzeCorrectionEnricher(enabledProperties(), client, new ObjectMapper());
        assertTrue(enricher.enrich(samplePlan(), List.of(), List.of()).isEmpty());

        org.mockito.Mockito.doReturn("not-json").when(client).generateStructuredJson(anyString(), anyMap());
        assertTrue(enricher.enrich(samplePlan(), List.of(), List.of()).isEmpty());
    }

    @Test
    void buildPromptShouldIncludeLastPaidInvoiceExamplesDeduplicatedAndCapped() {
        var client = mock(GeminiClient.class);
        var enricher = new OrganizzeCorrectionEnricher(enabledProperties(), client, new ObjectMapper());

        var categories = List.of(
            new OrganizzeCategory(10, "Mercado", "expenses", false),
            new OrganizzeCategory(20, "Transporte", "expenses", false)
        );
        var currentTransactions = List.of(
            new OrganizzeInvoiceTransaction(1, "Carrefour", LocalDate.of(2026, 12, 1), true, -10000, 1, 1, false, 10L)
        );

        var lastPaidTransactions = new java.util.ArrayList<OrganizzeInvoiceTransaction>();
        // Duplicate of current invoice (different case/whitespace) — should be deduplicated
        lastPaidTransactions.add(new OrganizzeInvoiceTransaction(2, " carrefour ", LocalDate.of(2026, 11, 1), true, -9000, 1, 1, false, 10L));
        // Uncategorized — should be skipped
        lastPaidTransactions.add(new OrganizzeInvoiceTransaction(3, "Sem Categoria", LocalDate.of(2026, 11, 2), true, -5000, 1, 1, false, null));
        // 45 distinct categorized entries — capped at MAX_LAST_PAID_EXAMPLES (40)
        for (int i = 1; i <= 45; i++) {
            lastPaidTransactions.add(new OrganizzeInvoiceTransaction(
                100 + i, "Loja " + i, LocalDate.of(2026, 11, 3), true, -1000, 1, 1, false, 20L
            ));
        }

        var prompt = enricher.buildPrompt(samplePlan(), categories, currentTransactions, lastPaidTransactions);

        assertTrue(prompt.contains("Exemplos de lançamentos já categorizados nesta fatura"));
        assertTrue(prompt.contains("  - Carrefour -> Mercado\n"));
        assertTrue(prompt.contains("Exemplos de lançamentos da última fatura paga no Organizze"));
        assertTrue(!prompt.contains("carrefour -> Mercado"));
        assertTrue(!prompt.contains("Sem Categoria"));
        assertTrue(prompt.contains("  - Loja 1 -> Transporte\n"));
        assertTrue(prompt.contains("  - Loja 40 -> Transporte\n"));
        assertTrue(!prompt.contains("  - Loja 41 -> Transporte\n"));
    }
}
