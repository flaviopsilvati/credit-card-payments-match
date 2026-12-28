package br.com.iamflaviops.creditcardpaymentsmatch.correction;

import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiClient;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiException;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeCategory;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoice;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceExpanded;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInvoiceTransaction;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeReadOnlyException;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeTransactionRequest;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeTransactionResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class OrganizzeCorrectionRunnerTests {

    private static CorrectionPlan samplePlan() {
        var existing = new OrganizzeInvoiceTransaction(
            77, "Spotify", LocalDate.of(2026, 12, 10), true, -2190, 1, 1, true
        );
        return new CorrectionPlan(
            42,
            323,
            LocalDate.of(2026, 12, 25),
            5000L,
            2190L,
            0L,
            List.of(
                new CorrectionAction.DeleteAction(existing),
                new CorrectionAction.CreateAction(
                    LocalDate.of(2026, 12, 13), 5000L, "ConectC*FlavioSilv",
                    "Criado via conciliação Bradesco", 42, 323
                )
            )
        );
    }

    @Test
    void proposeAndApplyShouldDoNothingWhenUserCancels() {
        var apiClient = mock(OrganizzeApiClient.class);
        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("n\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        verifyNoInteractions(apiClient);
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("[RECORRENTE - apenas esta ocorrência]"));
        assertTrue(output.contains("Nenhuma alteração foi feita"));
    }

    @Test
    void proposeAndApplyShouldDoNothingOnUnexpectedEof() {
        var apiClient = mock(OrganizzeApiClient.class);
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        verifyNoInteractions(apiClient);
    }

    @Test
    void proposeAndApplyShouldApplyAllAskCategoryAndRevalidate() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(1, "Salário", "earnings", false),
            new OrganizzeCategory(2, "Arquivada", "expenses", true),
            new OrganizzeCategory(3, "Transporte", "expenses", false),
            new OrganizzeCategory(4, "Alimentação", "expenses", false)
        ));
        when(apiClient.createTransaction(any())).thenReturn(
            new OrganizzeTransactionResponse(900, "ConectC*FlavioSilv", LocalDate.of(2026, 12, 13), -5000, 323L)
        );
        when(apiClient.getInvoice(42, 323)).thenReturn(new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            -5000, 0, -5000, 42,
            List.of(new OrganizzeInvoiceTransaction(900, "ConectC*FlavioSilv", LocalDate.of(2026, 12, 13), true, -5000, 1, 1, false)),
            List.of()
        ));

        var outBytes = new ByteArrayOutputStream();
        // s = apply all; 2 = Transporte (sorted: 1) Alimentação, 2) Transporte)
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("s\n2\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        verify(apiClient).deleteTransaction(77L);
        var captor = ArgumentCaptor.forClass(OrganizzeTransactionRequest.class);
        verify(apiClient).createTransaction(captor.capture());
        assertEquals(3L, captor.getValue().categoryId());
        assertEquals(-5000L, captor.getValue().amountCents());
        assertEquals(323L, captor.getValue().creditCardInvoiceId());
        verify(apiClient).getInvoice(42, 323);

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertFalse(output.contains("Salário"));
        assertFalse(output.contains("Arquivada"));
        assertTrue(output.contains("Aplicadas: 2 | Ignoradas: 0 | Falhas: 0"));
        assertTrue(output.contains("R$ 21,90 -> R$ 50,00"));
        assertTrue(output.contains("diferença: R$ 0,00"));
    }

    @Test
    void proposeAndApplyShouldSupportIndividualReviewAndNoCategory() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(4, "Alimentação", "expenses", false)
        ));
        when(apiClient.createTransaction(any())).thenReturn(
            new OrganizzeTransactionResponse(900, "ConectC*FlavioSilv", LocalDate.of(2026, 12, 13), -5000, 323L)
        );
        when(apiClient.getInvoice(42, 323)).thenReturn(new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            -7190, 0, -7190, 42,
            List.of(
                new OrganizzeInvoiceTransaction(77, "Spotify", LocalDate.of(2026, 12, 10), true, -2190, 1, 1, true),
                new OrganizzeInvoiceTransaction(900, "ConectC*FlavioSilv", LocalDate.of(2026, 12, 13), true, -5000, 1, 1, false)
            ),
            List.of()
        ));

        var outBytes = new ByteArrayOutputStream();
        // i = individual; p = skip delete; s = apply create; 0 = Sem categoria
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("i\np\ns\n0\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        verify(apiClient, never()).deleteTransaction(any(Long.class));
        var captor = ArgumentCaptor.forClass(OrganizzeTransactionRequest.class);
        verify(apiClient).createTransaction(captor.capture());
        assertNull(captor.getValue().categoryId());
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("Aplicadas: 1 | Ignoradas: 1 | Falhas: 0"));
    }

    @Test
    void proposeAndApplyShouldStopImmediatelyOnReadOnlyKey() {
        var apiClient = mock(OrganizzeApiClient.class);
        org.mockito.Mockito.doThrow(new OrganizzeReadOnlyException("403 read-only"))
            .when(apiClient).deleteTransaction(77L);

        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("s\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        verify(apiClient, never()).createTransaction(any());
        verify(apiClient, never()).getInvoice(any(Long.class), any(Long.class));
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("somente leitura"));
        assertTrue(output.contains("Aplicadas: 0 | Ignoradas: 0 | Falhas: 1"));
    }

    @Test
    void proposeAndApplyShouldReportAlreadyReconciledWhenPlanIsEmpty() {
        var apiClient = mock(OrganizzeApiClient.class);
        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );
        var emptyPlan = new CorrectionPlan(42, 323, LocalDate.of(2026, 12, 25), 5000L, 5000L, 0L, List.of());

        runner.proposeAndApply(emptyPlan);

        verifyNoInteractions(apiClient);
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("já está conciliada"));
        assertTrue(output.contains("R$ 50,00"));
    }

    @Test
    void proposeAndApplyShouldCancelRemainingInIndividualMode() {
        var apiClient = mock(OrganizzeApiClient.class);
        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("i\nc\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        verifyNoInteractions(apiClient);
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("Restante das ações cancelado."));
        assertTrue(output.contains("Aplicadas: 0 | Ignoradas: 2 | Falhas: 0"));
    }

    @Test
    void proposeAndApplyShouldContinueOnNonReadOnlyFailureAndWarnOnRevalidationFailure() {
        var apiClient = mock(OrganizzeApiClient.class);
        org.mockito.Mockito.doThrow(new br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiException("HTTP 500"))
            .when(apiClient).deleteTransaction(77L);
        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(4, "Alimentação", "expenses", false)
        ));
        when(apiClient.createTransaction(any())).thenReturn(
            new OrganizzeTransactionResponse(900, "ConectC*FlavioSilv", LocalDate.of(2026, 12, 13), -5000, 323L)
        );
        when(apiClient.getInvoice(42, 323))
            .thenThrow(new br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiException("timeout"));

        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("s\n1\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan());

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("HTTP 500"));
        assertTrue(output.contains("Aplicadas: 1 | Ignoradas: 0 | Falhas: 1"));
        assertTrue(output.contains("não foi possível reconsultar a fatura"));
    }

    @Test
    void proposeAndApplyShouldWarnAboutCreditsAndInstallmentsAndRepromptInvalidInputs() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(4, "Alimentação", "expenses", false)
        ));
        when(apiClient.createTransaction(any())).thenReturn(
            new OrganizzeTransactionResponse(900, "LOJA B", LocalDate.of(2026, 12, 13), -5000, 323L)
        );
        when(apiClient.getInvoice(42, 323)).thenReturn(new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            -5000, 0, -5000, 42, List.of(), List.of()
        ));

        var installmentTx = new OrganizzeInvoiceTransaction(
            88, "Geladeira", LocalDate.of(2026, 12, 10), true, -30000, 6, 2, false
        );
        var plan = new CorrectionPlan(
            42,
            323,
            LocalDate.of(2026, 12, 25),
            5000L,
            30000L,
            1500L,
            List.of(
                new CorrectionAction.DeleteAction(installmentTx),
                new CorrectionAction.CreateAction(
                    LocalDate.of(2026, 12, 13), 5000L, "LOJA B",
                    "Parcela 01/06 - Criado via conciliação Bradesco", 42, 323
                )
            )
        );

        var outBytes = new ByteArrayOutputStream();
        // invalid mode 'x' -> 'i'; invalid item 'x' -> 'p'; valid 's'; invalid category 'abc', '99' -> '1'
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("x\ni\nx\np\ns\nabc\n99\n1\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(plan);

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("créditos/estornos"));
        assertTrue(output.contains("[PARCELA 02/06 - apenas esta ocorrência]"));
        assertTrue(output.contains("[Parcela 01/06]"));
        assertTrue(output.contains("Opção inválida. Informe 's', 'i' ou 'n'."));
        assertTrue(output.contains("Opção inválida. Informe 's', 'p' ou 'c'."));
        assertTrue(output.contains("Opção inválida. Informe um número entre 0 e 1."));
        assertTrue(output.contains("Aplicadas: 1 | Ignoradas: 1 | Falhas: 0"));
    }

    @Test
    void proposeAndApplyShouldHandleEofDuringItemDecisionAndCategorySelection() {
        var apiClient = mock(OrganizzeApiClient.class);
        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(4, "Alimentação", "expenses", false)
        ));
        when(apiClient.createTransaction(any())).thenReturn(
            new OrganizzeTransactionResponse(900, "ConectC*FlavioSilv", LocalDate.of(2026, 12, 13), -5000, 323L)
        );
        when(apiClient.getInvoice(42, 323)).thenReturn(new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            -5000, 0, -5000, 42, List.of(), List.of()
        ));

        // EOF on item decision cancels remaining
        var runnerItemEof = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("i\n")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)
        );
        runnerItemEof.proposeAndApply(samplePlan());
        verifyNoInteractions(apiClient);

        // EOF on category selection falls back to null category
        var createOnlyPlan = new CorrectionPlan(
            42, 323, LocalDate.of(2026, 12, 25), 5000L, 0L, 0L,
            List.of(new CorrectionAction.CreateAction(
                LocalDate.of(2026, 12, 13), 5000L, "ConectC*FlavioSilv",
                "Criado via conciliação Bradesco", 42, 323
            ))
        );
        var runnerCatEof = new OrganizzeCorrectionRunner(
            apiClient,
            new BufferedReader(new StringReader("s\n")),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)
        );
        runnerCatEof.proposeAndApply(createOnlyPlan);

        var captor = ArgumentCaptor.forClass(OrganizzeTransactionRequest.class);
        verify(apiClient).createTransaction(captor.capture());
        assertNull(captor.getValue().categoryId());
    }

    @Test
    void proposeAndApplyShouldUseGeminiSuggestionsAndAcceptSuggestedCategoryOnEnter() {
        var apiClient = mock(OrganizzeApiClient.class);
        var enricher = mock(br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher.class);

        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(3, "Transporte", "expenses", false),
            new OrganizzeCategory(4, "Alimentação", "expenses", false)
        ));
        when(enricher.isEnabled()).thenReturn(true);
        when(enricher.enrich(any(), any(), any(), any())).thenReturn(
            new br.com.iamflaviops.creditcardpaymentsmatch.gemini.CorrectionSuggestions(
                java.util.Map.of(
                    1,
                    new br.com.iamflaviops.creditcardpaymentsmatch.gemini.CorrectionSuggestions.CreateSuggestion(
                        "ConectCar",
                        3L,
                        "Pedágio"
                    )
                ),
                List.of("Possível recarga de pedágio ainda não registrada.")
            )
        );
        when(apiClient.createTransaction(any())).thenReturn(
            new OrganizzeTransactionResponse(900, "ConectCar", LocalDate.of(2026, 12, 13), -5000, 323L)
        );
        when(apiClient.getInvoice(42, 323)).thenReturn(new OrganizzeInvoiceExpanded(
            323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14),
            -5000, 0, -5000, 42, List.of(), List.of()
        ));

        var outBytes = new ByteArrayOutputStream();
        // s = apply all, empty line = accept suggested category (Transporte)
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            enricher,
            new BufferedReader(new StringReader("s\n\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan(), List.of());

        var captor = ArgumentCaptor.forClass(OrganizzeTransactionRequest.class);
        verify(apiClient).createTransaction(captor.capture());
        assertEquals("ConectCar", captor.getValue().description());
        assertEquals(3L, captor.getValue().categoryId());
        assertTrue(captor.getValue().notes().contains("Original Bradesco: ConectC*FlavioSilv"));

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("Analisando divergências com o Gemini"));
        assertTrue(output.contains("pronto ("));
        assertTrue(output.contains("enriquecidas pelo Gemini"));
        assertTrue(output.contains("ConectCar (original: ConectC*FlavioSilv)"));
        assertTrue(output.contains("[cat. sugerida: Transporte]"));
        assertTrue(output.contains("Observações do Gemini:"));
        assertTrue(output.contains("Possível recarga de pedágio ainda não registrada."));
        assertTrue(output.contains("(Enter para aceitar sugestão: Transporte)"));
    }

    @Test
    void proposeAndApplyShouldShowNoSuggestionsStatusWhenGeminiReturnsEmpty() {
        var apiClient = mock(OrganizzeApiClient.class);
        var enricher = mock(br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher.class);

        when(apiClient.listCategories()).thenReturn(List.of());
        when(enricher.isEnabled()).thenReturn(true);
        when(enricher.enrich(any(), any(), any(), any())).thenReturn(
            br.com.iamflaviops.creditcardpaymentsmatch.gemini.CorrectionSuggestions.empty()
        );

        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            enricher,
            new BufferedReader(new StringReader("n\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan(), List.of());

        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("Analisando divergências com o Gemini"));
        assertTrue(output.contains("sem sugestões ("));
        assertTrue(output.contains("Nenhuma alteração foi feita"));
    }

    @Test
    void proposeAndApplyShouldForwardLastPaidInvoiceTransactionsToGeminiEnricher() {
        var apiClient = mock(OrganizzeApiClient.class);
        var enricher = mock(br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher.class);

        when(apiClient.listCategories()).thenReturn(List.of(
            new OrganizzeCategory(10, "Mercado", "expenses", false)
        ));
        when(apiClient.listInvoices(42L, LocalDate.of(2025, 12, 1), LocalDate.of(2026, 12, 31))).thenReturn(List.of(
            // Current invoice (even if paid, must be ignored)
            new OrganizzeInvoice(323, LocalDate.of(2026, 12, 25), LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 14), 5000, 5000, 0, 42),
            // Future zeroed invoice (must be ignored)
            new OrganizzeInvoice(324, LocalDate.of(2027, 1, 25), LocalDate.of(2026, 12, 15), LocalDate.of(2027, 1, 14), 0, 0, 0, 42),
            // Partially paid invoice (must be ignored)
            new OrganizzeInvoice(322, LocalDate.of(2026, 11, 25), LocalDate.of(2026, 10, 15), LocalDate.of(2026, 11, 14), 6000, 3000, 3000, 42),
            // Most recent fully paid invoice (must be selected)
            new OrganizzeInvoice(321, LocalDate.of(2026, 10, 25), LocalDate.of(2026, 9, 15), LocalDate.of(2026, 10, 14), 4500, 4500, 0, 42),
            // Older fully paid invoice (must not win over 321)
            new OrganizzeInvoice(320, LocalDate.of(2026, 9, 25), LocalDate.of(2026, 8, 15), LocalDate.of(2026, 9, 14), 4000, 4000, 0, 42)
        ));
        var lastPaidTx = List.of(
            new OrganizzeInvoiceTransaction(500, "Padaria Central", LocalDate.of(2026, 10, 10), true, -2500, 1, 1, false, 10L)
        );
        when(apiClient.getInvoice(42L, 321L)).thenReturn(new OrganizzeInvoiceExpanded(
            321, LocalDate.of(2026, 10, 25), LocalDate.of(2026, 9, 15), LocalDate.of(2026, 10, 14),
            4500, 4500, 0, 42, lastPaidTx, List.of()
        ));
        when(enricher.isEnabled()).thenReturn(true);
        when(enricher.enrich(any(), any(), any(), any())).thenReturn(
            br.com.iamflaviops.creditcardpaymentsmatch.gemini.CorrectionSuggestions.empty()
        );

        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            enricher,
            new BufferedReader(new StringReader("n\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan(), List.of());

        verify(apiClient).getInvoice(42L, 321L);
        verify(enricher).enrich(any(), any(), any(), org.mockito.ArgumentMatchers.eq(lastPaidTx));
    }

    @Test
    void proposeAndApplyShouldFallbackGracefullyWhenLastPaidInvoiceLookupFails() {
        var apiClient = mock(OrganizzeApiClient.class);
        var enricher = mock(br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher.class);

        when(apiClient.listCategories()).thenReturn(List.of());
        when(apiClient.listInvoices(42L, LocalDate.of(2025, 12, 1), LocalDate.of(2026, 12, 31)))
            .thenThrow(new OrganizzeApiException("API timeout"));
        when(enricher.isEnabled()).thenReturn(true);
        when(enricher.enrich(any(), any(), any(), any())).thenReturn(
            br.com.iamflaviops.creditcardpaymentsmatch.gemini.CorrectionSuggestions.empty()
        );

        var outBytes = new ByteArrayOutputStream();
        var runner = new OrganizzeCorrectionRunner(
            apiClient,
            enricher,
            new BufferedReader(new StringReader("n\n")),
            new PrintStream(outBytes, true, StandardCharsets.UTF_8)
        );

        runner.proposeAndApply(samplePlan(), List.of());

        verify(enricher).enrich(any(), any(), any(), org.mockito.ArgumentMatchers.eq(List.of()));
        var output = outBytes.toString(StandardCharsets.UTF_8);
        assertTrue(output.contains("não foi possível carregar a última fatura paga"));
        assertTrue(output.contains("Nenhuma alteração foi feita"));
    }
}
