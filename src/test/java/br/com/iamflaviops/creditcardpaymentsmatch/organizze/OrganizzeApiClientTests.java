package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class OrganizzeApiClientTests {

    private HttpClient httpClient;
    private OrganizzeApiProperties properties;
    private OrganizzeApiClient client;

    @BeforeEach
    void setUp() {
        httpClient = mock(HttpClient.class);

        properties = new OrganizzeApiProperties();
        properties.setBaseUrl("https://api.organizze.com.br/rest/v2/");
        properties.setEmail("user@example.com");
        properties.setKey("secret-key");

        var objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

        client = new OrganizzeApiClient(properties, objectMapper, httpClient);
    }

    @Test
    void listCreditCardsShouldSendBasicAuthAndUserAgentAndParseResponse() throws Exception {
        var body = """
            [
              {
                "id": 42,
                "name": "Bradesco Visa",
                "closing_day": 25,
                "due_day": 5,
                "archived": false,
                "default": true,
                "card_network": "visa"
              }
            ]
            """;
        stubResponse(200, body);

        var cards = client.listCreditCards();

        var request = captureRequest();
        var expectedAuth = "Basic " + Base64.getEncoder()
            .encodeToString("user@example.com:secret-key".getBytes(StandardCharsets.UTF_8));
        assertEquals("https://api.organizze.com.br/rest/v2/credit_cards", request.uri().toString());
        assertEquals("GET", request.method());
        assertEquals(expectedAuth, request.headers().firstValue("Authorization").orElseThrow());
        assertEquals("credit-card-payments-match/1.0 (user@example.com)",
            request.headers().firstValue("User-Agent").orElseThrow());
        assertEquals("application/json", request.headers().firstValue("Accept").orElseThrow());
        assertEquals(1, cards.size());
        assertEquals(new OrganizzeCreditCard(42, "Bradesco Visa", 25, 5, false, true), cards.get(0));
    }

    @Test
    void listInvoicesShouldPassDateRangeQueryParamsAndParseResponse() throws Exception {
        var body = """
            [
              {
                "id": 100,
                "date": "2026-12-05",
                "starting_date": "2026-10-25",
                "closing_date": "2026-11-24",
                "amount_cents": 345020,
                "payment_amount_cents": 0,
                "balance_cents": 345020,
                "credit_card_id": 42
              }
            ]
            """;
        stubResponse(200, body);

        var invoices = client.listInvoices(42, LocalDate.of(2025, 12, 1), LocalDate.of(2027, 2, 28));

        var request = captureRequest();
        assertEquals(
            "https://api.organizze.com.br/rest/v2/credit_cards/42/invoices?start_date=2025-12-01&end_date=2027-02-28",
            request.uri().toString()
        );
        assertEquals(1, invoices.size());
        assertEquals(100, invoices.get(0).id());
        assertEquals(LocalDate.of(2026, 12, 5), invoices.get(0).date());
        assertEquals(345020, invoices.get(0).amountCents());
    }

    @Test
    void getInvoiceShouldParseExpandedTransactionsAndIgnoreStringTags() throws Exception {
        var body = """
            {
              "id": 100,
              "date": "2026-12-05",
              "starting_date": "2026-10-25",
              "closing_date": "2026-11-24",
              "amount_cents": -2790,
              "payment_amount_cents": 0,
              "balance_cents": -2790,
              "credit_card_id": 42,
              "transactions": [
                {
                  "id": 1,
                  "description": "TV Premium",
                  "date": "2026-11-11",
                  "paid": true,
                  "amount_cents": -2790,
                  "total_installments": 1,
                  "installment": 1,
                  "recurring": false,
                  "tags": "assinatura,mensal"
                }
              ],
              "payments": [
                {
                  "id": 2,
                  "description": "Pagamento fatura",
                  "date": "2026-12-05",
                  "paid": true,
                  "amount_cents": 2790,
                  "tags": ""
                }
              ]
            }
            """;
        stubResponse(200, body);

        var invoice = client.getInvoice(42, 100);

        var request = captureRequest();
        assertEquals("https://api.organizze.com.br/rest/v2/credit_cards/42/invoices/100", request.uri().toString());
        assertEquals(100, invoice.id());
        assertEquals(1, invoice.transactions().size());
        assertEquals("TV Premium", invoice.transactions().get(0).description());
        assertEquals(-2790, invoice.transactions().get(0).amountCents());
        assertEquals(1, invoice.payments().size());
    }

    @Test
    void getShouldThrowDescriptiveExceptionOn401() throws Exception {
        stubResponse(401, "{\"error\":\"Não autorizado\"}");

        var ex = assertThrows(OrganizzeApiException.class, () -> client.listCreditCards());
        assertTrue(ex.getMessage().contains("401"));
    }

    @Test
    void getShouldThrowDescriptiveExceptionOn404() throws Exception {
        stubResponse(404, "{\"error\":\"registro não encontrado\"}");

        var ex = assertThrows(OrganizzeApiException.class, () -> client.getInvoice(42, 999));
        assertTrue(ex.getMessage().contains("404"));
    }

    @Test
    void getShouldThrowDescriptiveExceptionOn500() throws Exception {
        stubResponse(500, "boom");

        var ex = assertThrows(OrganizzeApiException.class, () -> client.listCreditCards());
        assertTrue(ex.getMessage().contains("500"));
        assertTrue(ex.getMessage().contains("boom"));
    }

    @Test
    void getShouldWrapIoExceptions() throws Exception {
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler()))
            .thenThrow(new IOException("network down"));

        var ex = assertThrows(OrganizzeApiException.class, () -> client.listCreditCards());
        assertTrue(ex.getMessage().contains("/credit_cards"));
    }

    @Test
    void validateShouldFailWhenCredentialsAreMissing() {
        var missing = new OrganizzeApiProperties();
        var ex = assertThrows(OrganizzeApiException.class, missing::validate);
        assertTrue(ex.getMessage().contains("ORGANIZZE_EMAIL"));
    }

    @Test
    void resolvedUserAgentShouldPreferExplicitValue() {
        properties.setUserAgent("custom-agent/2.0");
        assertEquals("custom-agent/2.0", properties.resolvedUserAgent());
    }

    @Test
    void listCategoriesShouldParseCategoriesResponse() throws Exception {
        var body = """
            [
              {"id": 10, "name": "Alimentação", "kind": "expenses", "archived": false},
              {"id": 20, "name": "Salário", "kind": "earnings", "archived": false}
            ]
            """;
        stubResponse(200, body);

        var categories = client.listCategories();

        var request = captureRequest();
        assertEquals("https://api.organizze.com.br/rest/v2/categories", request.uri().toString());
        assertEquals(2, categories.size());
        assertEquals(new OrganizzeCategory(10, "Alimentação", "expenses", false), categories.get(0));
    }

    @Test
    void createTransactionShouldPostJsonAndExpect201() throws Exception {
        var body = """
            {
              "id": 999,
              "description": "ConectC*FlavioSilv",
              "date": "2026-12-13",
              "amount_cents": -5000,
              "credit_card_invoice_id": 323
            }
            """;
        stubResponse(201, body);

        var payload = new OrganizzeTransactionRequest(
            "ConectC*FlavioSilv",
            LocalDate.of(2026, 12, 13),
            -5000L,
            10L,
            "Criado via conciliação Bradesco",
            42L,
            323L
        );

        var created = client.createTransaction(payload);

        var request = captureRequest();
        assertEquals("POST", request.method());
        assertEquals("https://api.organizze.com.br/rest/v2/transactions", request.uri().toString());
        assertEquals("application/json", request.headers().firstValue("Content-Type").orElseThrow());
        assertEquals(999L, created.id());
        assertEquals(-5000L, created.amountCents());
        assertEquals(323L, created.creditCardInvoiceId());
    }

    @Test
    void deleteTransactionShouldSendDeleteAndExpect200() throws Exception {
        stubResponse(200, "{\"id\": 77, \"deleted\": true}");

        client.deleteTransaction(77L);

        var request = captureRequest();
        assertEquals("DELETE", request.method());
        assertEquals("https://api.organizze.com.br/rest/v2/transactions/77", request.uri().toString());
    }

    @Test
    void deleteTransactionShouldThrowReadOnlyExceptionOn403() throws Exception {
        stubResponse(403, "{\"error\": \"Esta API Key é somente leitura\"}");

        var ex = assertThrows(OrganizzeReadOnlyException.class, () -> client.deleteTransaction(77L));
        assertTrue(ex.getMessage().contains("403"));
        assertTrue(ex.getMessage().contains("read-only"));
    }

    @Test
    void createTransactionShouldThrowValidationDetailsOn422() throws Exception {
        stubResponse(422, "{\"errors\":{\"amount_cents\":[\"não pode ficar em branco\"]}}");

        var payload = new OrganizzeTransactionRequest(
            "Teste", LocalDate.of(2026, 12, 13), -100L, null, null, 42L, 323L
        );

        var ex = assertThrows(OrganizzeApiException.class, () -> client.createTransaction(payload));
        assertTrue(ex.getMessage().contains("422"));
        assertTrue(ex.getMessage().contains("amount_cents"));
    }

    @Test
    void getShouldThrowAndRestoreInterruptFlagOnInterruptedException() throws Exception {
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler()))
            .thenThrow(new InterruptedException("stop"));

        try {
            var ex = assertThrows(OrganizzeApiException.class, () -> client.listCreditCards());
            assertTrue(ex.getMessage().contains("Interrupted"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void listCreditCardsShouldThrowOnInvalidJson() throws Exception {
        stubResponse(200, "not-json");

        var ex = assertThrows(OrganizzeApiException.class, () -> client.listCreditCards());
        assertTrue(ex.getMessage().contains("credit cards"));
    }

    @Test
    void getInvoiceShouldThrowOnInvalidJson() throws Exception {
        stubResponse(200, "not-json");

        var ex = assertThrows(OrganizzeApiException.class, () -> client.getInvoice(42, 100));
        assertTrue(ex.getMessage().contains("invoice 100"));
    }

    @Test
    void createTransactionShouldThrowOnInvalidResponseJson() throws Exception {
        stubResponse(201, "not-json");

        var payload = new OrganizzeTransactionRequest(
            "Teste", LocalDate.of(2026, 12, 13), -100L, null, null, 42L, 323L
        );

        var ex = assertThrows(OrganizzeApiException.class, () -> client.createTransaction(payload));
        assertTrue(ex.getMessage().contains("created Organizze transaction"));
    }

    @Test
    void validateShouldFailWhenBaseUrlIsBlank() {
        var invalid = new OrganizzeApiProperties();
        invalid.setBaseUrl("   ");
        invalid.setEmail("user@example.com");
        invalid.setKey("secret");

        var ex = assertThrows(OrganizzeApiException.class, invalid::validate);
        assertTrue(ex.getMessage().contains("base-url"));
    }

    @SuppressWarnings("unchecked")
    private void stubResponse(int status, String body) throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler())).thenReturn(response);
    }

    private HttpRequest captureRequest() throws Exception {
        var captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), anyStringBodyHandler());
        return captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse.BodyHandler<String> anyStringBodyHandler() {
        return any(HttpResponse.BodyHandler.class);
    }
}
