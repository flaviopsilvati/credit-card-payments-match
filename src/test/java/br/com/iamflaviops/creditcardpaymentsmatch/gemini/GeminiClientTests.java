package br.com.iamflaviops.creditcardpaymentsmatch.gemini;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class GeminiClientTests {

    private HttpClient httpClient;
    private GeminiApiProperties properties;
    private GeminiClient client;

    @BeforeEach
    void setUp() {
        httpClient = mock(HttpClient.class);

        properties = new GeminiApiProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("https://generativelanguage.googleapis.com/");
        properties.setKey("gemini-secret");
        properties.setModel("gemini-helium");
        properties.setTimeoutSeconds(15);

        client = new GeminiClient(properties, new ObjectMapper(), httpClient);
    }

    @Test
    void generateStructuredJsonShouldSendApiKeyHeaderAndExtractCandidateText() throws Exception {
        var apiResponse = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "{\\"createSuggestions\\":[],\\"hints\\":[\\"ok\\"]}" }
                    ]
                  }
                }
              ]
            }
            """;
        stubResponse(200, apiResponse);

        var text = client.generateStructuredJson("prompt", Map.of("type", "OBJECT"));

        var captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient).send(captor.capture(), anyStringBodyHandler());
        var request = captor.getValue();

        assertEquals("POST", request.method());
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-helium:generateContent",
            request.uri().toString()
        );
        assertEquals("gemini-secret", request.headers().firstValue("x-goog-api-key").orElseThrow());
        assertEquals("application/json", request.headers().firstValue("Content-Type").orElseThrow());
        assertEquals("{\"createSuggestions\":[],\"hints\":[\"ok\"]}", text);
    }

    @Test
    void generateStructuredJsonShouldFailWhenNotConfigured() {
        var unconfigured = new GeminiApiProperties();
        var localClient = new GeminiClient(unconfigured, new ObjectMapper(), httpClient);

        assertThrows(GeminiApiException.class, () -> localClient.generateStructuredJson("hi", Map.of()));
    }

    @Test
    void generateStructuredJsonShouldThrowOnNon200Status() throws Exception {
        stubResponse(400, "{\"error\":\"bad request\"}");

        var ex = assertThrows(GeminiApiException.class, () -> client.generateStructuredJson("hi", Map.of()));
        assertTrue(ex.getMessage().contains("400"));
        assertTrue(ex.getMessage().contains("bad request"));
        verify(httpClient, times(1)).send(any(HttpRequest.class), anyStringBodyHandler());
    }

    @Test
    void generateStructuredJsonShouldFallbackToHydrogenOn503() throws Exception {
        var successBody = """
            {
              "candidates": [
                { "content": { "parts": [ { "text": "{\\"createSuggestions\\":[],\\"hints\\":[\\"via hydrogen\\"]}" } ] } }
              ]
            }
            """;
        stubResponses(
            mockResponse(503, "{\"error\":{\"code\":503,\"status\":\"UNAVAILABLE\"}}"),
            mockResponse(200, successBody)
        );

        var text = client.generateStructuredJson("prompt", Map.of("type", "OBJECT"));

        var captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient, times(2)).send(captor.capture(), anyStringBodyHandler());
        var uris = captor.getAllValues().stream().map(req -> req.uri().toString()).toList();
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-helium:generateContent",
            uris.get(0)
        );
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-hydrogen:generateContent",
            uris.get(1)
        );
        assertEquals("{\"createSuggestions\":[],\"hints\":[\"via hydrogen\"]}", text);
    }

    @Test
    void generateStructuredJsonShouldFallbackOn429AndThrowCombinedErrorIfBothFail() throws Exception {
        stubResponses(
            mockResponse(429, "{\"error\":\"quota exceeded\"}"),
            mockResponse(503, "{\"error\":\"unavailable\"}")
        );

        var ex = assertThrows(GeminiApiException.class, () -> client.generateStructuredJson("hi", Map.of()));
        verify(httpClient, times(2)).send(any(HttpRequest.class), anyStringBodyHandler());
        assertTrue(ex.getMessage().contains("gemini-helium"));
        assertTrue(ex.getMessage().contains("429"));
        assertTrue(ex.getMessage().contains("gemini-hydrogen"));
        assertTrue(ex.getMessage().contains("503"));
    }

    @Test
    void generateStructuredJsonShouldFallbackOnIoException() throws Exception {
        var successBody = """
            {
              "candidates": [
                { "content": { "parts": [ { "text": "{\\"ok\\":true}" } ] } }
              ]
            }
            """;
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler()))
            .thenThrow(new IOException("connection reset"))
            .thenReturn(mockResponse(200, successBody));

        var text = client.generateStructuredJson("hi", Map.of());

        verify(httpClient, times(2)).send(any(HttpRequest.class), anyStringBodyHandler());
        assertEquals("{\"ok\":true}", text);
    }

    @Test
    void generateStructuredJsonShouldNotFallbackWhenFallbackIsBlankOrSameAsPrimary() throws Exception {
        properties.setFallbackModel("gemini-helium");
        stubResponse(503, "{\"error\":\"unavailable\"}");

        assertThrows(GeminiApiException.class, () -> client.generateStructuredJson("hi", Map.of()));
        verify(httpClient, times(1)).send(any(HttpRequest.class), anyStringBodyHandler());
    }

    @Test
    void generateStructuredJsonShouldThrowOnIoException() throws Exception {
        properties.setFallbackModel("");
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler()))
            .thenThrow(new IOException("connection reset"));

        var ex = assertThrows(GeminiApiException.class, () -> client.generateStructuredJson("hi", Map.of()));
        assertTrue(ex.getMessage().contains("Failed to call Gemini API"));
        verify(httpClient, times(1)).send(any(HttpRequest.class), anyStringBodyHandler());
    }

    @Test
    void generateStructuredJsonShouldThrowAndRestoreInterruptFlag() throws Exception {
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler()))
            .thenThrow(new InterruptedException("stop"));

        try {
            var ex = assertThrows(GeminiApiException.class, () -> client.generateStructuredJson("hi", Map.of()));
            assertTrue(ex.getMessage().contains("Interrupted"));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void generateStructuredJsonShouldThrowWhenCandidatesMissingOrEmpty() throws Exception {
        stubResponse(200, "{\"candidates\":[]}");

        var ex = assertThrows(GeminiApiException.class, () -> client.generateStructuredJson("hi", Map.of()));
        assertTrue(ex.getMessage().contains("no candidates"));
    }

    private void stubResponse(int status, String body) throws Exception {
        var response = mockResponse(status, body);
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler())).thenReturn(response);
    }

    @SuppressWarnings("unchecked")
    private void stubResponses(HttpResponse<String> first, HttpResponse<String> second) throws Exception {
        when(httpClient.send(any(HttpRequest.class), anyStringBodyHandler())).thenReturn(first, second);
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<String> mockResponse(int status, String body) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse.BodyHandler<String> anyStringBodyHandler() {
        return any(HttpResponse.BodyHandler.class);
    }
}
