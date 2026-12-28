package br.com.iamflaviops.creditcardpaymentsmatch.gemini;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.List;
import java.util.Map;

@Component
public class GeminiClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final GeminiApiProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Autowired
    public GeminiClient(GeminiApiProperties properties, ObjectMapper objectMapper) {
        this(
            properties,
            objectMapper,
            HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .build()
        );
    }

    GeminiClient(GeminiApiProperties properties, ObjectMapper objectMapper, HttpClient httpClient) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    public String generateStructuredJson(String prompt, Map<String, Object> responseSchema) {
        if (!properties.isConfigured()) {
            throw new GeminiApiException("Gemini API is not configured or disabled.");
        }

        var path = String.format("/v1beta/models/%s:generateContent", properties.getModel().trim());
        var uri = URI.create(properties.normalizedBaseUrl() + path);

        var payload = Map.of(
            "contents", List.of(
                Map.of("parts", List.of(Map.of("text", prompt)))
            ),
            "generationConfig", Map.of(
                "responseMimeType", "application/json",
                "responseSchema", responseSchema
            )
        );

        final String body;
        try {
            body = objectMapper.writeValueAsString(payload);
        } catch (IOException e) {
            throw new GeminiApiException("Failed to serialize Gemini request payload", e);
        }

        var request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(Math.max(1, properties.getTimeoutSeconds())))
            .header("x-goog-api-key", properties.getKey().trim())
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
            .build();

        final HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GeminiApiException("Interrupted while calling Gemini API: " + path, e);
        } catch (IOException e) {
            throw new GeminiApiException("Failed to call Gemini API: " + path, e);
        }

        int status = response.statusCode();
        if (status != 200) {
            throw new GeminiApiException(
                String.format("Gemini API returned HTTP %d for %s: %s", status, path, response.body())
            );
        }

        return extractText(response.body());
    }

    private String extractText(String responseJson) {
        final JsonNode root;
        try {
            root = objectMapper.readTree(responseJson);
        } catch (IOException e) {
            throw new GeminiApiException("Failed to parse Gemini API response", e);
        }

        var candidates = root.path("candidates");
        if (!candidates.isArray() || candidates.isEmpty()) {
            throw new GeminiApiException("Gemini API returned no candidates.");
        }

        var parts = candidates.get(0).path("content").path("parts");
        if (!parts.isArray() || parts.isEmpty()) {
            throw new GeminiApiException("Gemini API candidate contained no content parts.");
        }

        var text = parts.get(0).path("text").asText(null);
        if (text == null || text.isBlank()) {
            throw new GeminiApiException("Gemini API returned empty text content.");
        }

        return text;
    }
}
