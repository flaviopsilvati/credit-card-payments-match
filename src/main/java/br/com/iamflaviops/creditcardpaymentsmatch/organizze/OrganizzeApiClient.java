package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Set;

@Component
public class OrganizzeApiClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private static final TypeReference<List<OrganizzeCreditCard>> CREDIT_CARD_LIST = new TypeReference<>() {};
    private static final TypeReference<List<OrganizzeInvoice>> INVOICE_LIST = new TypeReference<>() {};
    private static final TypeReference<List<OrganizzeCategory>> CATEGORY_LIST = new TypeReference<>() {};

    private final OrganizzeApiProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public OrganizzeApiClient(OrganizzeApiProperties properties, ObjectMapper objectMapper) {
        this(
            properties,
            objectMapper,
            HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build()
        );
    }

    OrganizzeApiClient(OrganizzeApiProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    public List<OrganizzeCreditCard> listCreditCards() {
        var json = get("/credit_cards");
        return deserialize(json, CREDIT_CARD_LIST, "credit cards");
    }

    public List<OrganizzeInvoice> listInvoices(long creditCardId, LocalDate startDate, LocalDate endDate) {
        var path = String.format(
            "/credit_cards/%d/invoices?start_date=%s&end_date=%s",
            creditCardId,
            startDate,
            endDate
        );
        var json = get(path);
        return deserialize(json, INVOICE_LIST, "invoices");
    }

    public OrganizzeInvoiceExpanded getInvoice(long creditCardId, long invoiceId) {
        var path = String.format("/credit_cards/%d/invoices/%d", creditCardId, invoiceId);
        var json = get(path);
        try {
            return objectMapper.readValue(json, OrganizzeInvoiceExpanded.class);
        } catch (IOException e) {
            throw new OrganizzeApiException("Failed to deserialize Organizze invoice " + invoiceId, e);
        }
    }

    public List<OrganizzeCategory> listCategories() {
        var json = get("/categories");
        return deserialize(json, CATEGORY_LIST, "categories");
    }

    public OrganizzeTransactionResponse createTransaction(OrganizzeTransactionRequest payload) {
        var path = "/transactions";
        final String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (IOException e) {
            throw new OrganizzeApiException("Failed to serialize transaction request", e);
        }

        var request = baseRequest(path)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build();

        var responseJson = send(request, path, Set.of(201));
        try {
            return objectMapper.readValue(responseJson, OrganizzeTransactionResponse.class);
        } catch (IOException e) {
            throw new OrganizzeApiException("Failed to deserialize created Organizze transaction", e);
        }
    }

    public void deleteTransaction(long transactionId) {
        var path = "/transactions/" + transactionId;
        var request = baseRequest(path)
            .DELETE()
            .build();

        send(request, path, Set.of(200));
    }

    private String get(String path) {
        var request = baseRequest(path)
            .GET()
            .build();
        return send(request, path, Set.of(200));
    }

    private HttpRequest.Builder baseRequest(String path) {
        properties.validate();
        var uri = URI.create(properties.normalizedBaseUrl() + path);
        return HttpRequest.newBuilder(uri)
            .timeout(REQUEST_TIMEOUT)
            .header("Authorization", basicAuthHeader())
            .header("User-Agent", properties.resolvedUserAgent())
            .header("Accept", "application/json");
    }

    private String send(HttpRequest request, String path, Set<Integer> expectedStatuses) {
        final HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OrganizzeApiException("Interrupted while calling Organizze API: " + path, e);
        } catch (IOException e) {
            throw new OrganizzeApiException("Failed to call Organizze API: " + path, e);
        }

        var status = response.statusCode();
        if (expectedStatuses.contains(status)) {
            return response.body();
        }
        if (status == 401) {
            throw new OrganizzeApiException(
                "Organizze API returned 401 Unauthorized for " + path
                    + ". Check ORGANIZZE_EMAIL, ORGANIZZE_API_KEY, User-Agent header, and active license."
            );
        }
        if (status == 403) {
            throw new OrganizzeReadOnlyException(
                "Organizze API returned 403 Forbidden for " + path
                    + ". Your API key appears to be read-only. Generate a key with write access under "
                    + "Configurações → Chaves de API to apply corrections."
            );
        }
        if (status == 404) {
            throw new OrganizzeApiException("Organizze API returned 404 Not Found for " + path);
        }
        throw new OrganizzeApiException(
            String.format("Organizze API returned HTTP %d for %s: %s", status, path, response.body())
        );
    }

    private <T> T deserialize(String json, TypeReference<T> typeReference, String resourceName) {
        try {
            return objectMapper.readValue(json, typeReference);
        } catch (IOException e) {
            throw new OrganizzeApiException("Failed to deserialize Organizze " + resourceName, e);
        }
    }

    private String basicAuthHeader() {
        var credentials = properties.getEmail().trim() + ":" + properties.getKey().trim();
        var encoded = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        return "Basic " + encoded;
    }
}
