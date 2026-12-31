package br.com.iamflaviops.creditcardpaymentsmatch.config;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AppConfigTests {

    private record SamplePayload(LocalDate date, String name) {
    }

    private static ClassLoader classLoaderWith(Map<String, String> resources) {
        return new ClassLoader(AppConfigTests.class.getClassLoader()) {
            @Override
            public InputStream getResourceAsStream(String name) {
                if (resources.containsKey(name)) {
                    return new ByteArrayInputStream(resources.get(name).getBytes(StandardCharsets.UTF_8));
                }
                return null;
            }
        };
    }

    @Test
    void loadShouldMergeLocalYamlAndLetEnvVarsTakePrecedence() {
        var baseYaml = """
            organizze:
              source: ${ORGANIZZE_SOURCE:api}
              api:
                base-url: https://api.organizze.com.br/rest/v2
                email: ${ORGANIZZE_EMAIL:}
                key: ${ORGANIZZE_API_KEY:}
                invoice-lookback-months: 12
                invoice-lookahead-months: 2
            gemini:
              api:
                enabled: ${GEMINI_ENABLED:true}
                base-url: https://generativelanguage.googleapis.com
                key: ${GEMINI_API_KEY:}
                model: ${GEMINI_MODEL:gemini-helium}
                timeout-seconds: 30
            """;
        var localYaml = """
            organizze:
              api:
                email: local@example.com
                key: local-organizze-key
                invoice-lookback-months: 6
            gemini:
              api:
                key: local-gemini-key
                model: local-model
            """;

        var cl = classLoaderWith(Map.of(
            "application.yml", baseYaml,
            "application-local.yml", localYaml
        ));
        var env = Map.of(
            "BRADESCO_SOURCE", "txt",
            "BRADESCO_PDF_PATH", "/custom/fatura.pdf",
            "ORGANIZZE_API_KEY", "env-organizze-key",
            "GEMINI_ENABLED", "false"
        );

        var config = AppConfig.load(cl, env);

        assertEquals("txt", config.bradescoSource());
        assertEquals("/custom/fatura.pdf", config.bradescoPdfPath());
        assertEquals("src/main/resources/bradesco.txt", config.bradescoTxtPath());
        assertEquals("api", config.organizzeSource());
        assertEquals("local@example.com", config.organizzeApiProperties().getEmail());
        assertEquals("env-organizze-key", config.organizzeApiProperties().getKey());
        assertEquals(6, config.organizzeApiProperties().getInvoiceLookbackMonths());
        assertEquals(2, config.organizzeApiProperties().getInvoiceLookaheadMonths());
        assertFalse(config.geminiApiProperties().isEnabled());
        assertEquals("local-gemini-key", config.geminiApiProperties().getKey());
        assertEquals("local-model", config.geminiApiProperties().getModel());
        assertEquals("gemini-hydrogen", config.geminiApiProperties().getFallbackModel());
    }

    @Test
    void loadShouldWorkWhenLocalYamlIsAbsent() {
        var baseYaml = """
            organizze:
              source: ${ORGANIZZE_SOURCE:file}
              api:
                invoice-lookback-months: 18
            gemini:
              api:
                model: ${GEMINI_MODEL:gemini-helium}
            """;
        var cl = classLoaderWith(Map.of("application.yml", baseYaml));

        var config = AppConfig.load(cl, Map.of("GEMINI_FALLBACK_MODEL", "custom-fallback"));

        assertEquals("file", config.organizzeSource());
        assertEquals(18, config.organizzeApiProperties().getInvoiceLookbackMonths());
        assertEquals("gemini-helium", config.geminiApiProperties().getModel());
        assertEquals("custom-fallback", config.geminiApiProperties().getFallbackModel());
        assertFalse(config.geminiApiProperties().isConfigured());
    }

    @Test
    void loadShouldRejectInvalidIntegerProperty() {
        var baseYaml = """
            organizze:
              api:
                invoice-lookback-months: not-a-number
            """;
        var cl = classLoaderWith(Map.of("application.yml", baseYaml));

        assertThrows(IllegalArgumentException.class, () -> AppConfig.load(cl, Map.of()));
    }

    @Test
    void resolvePlaceholdersShouldHandleDefaultsAndEnvValues() {
        assertEquals("api", AppConfig.resolvePlaceholders("${ORGANIZZE_SOURCE:api}", Map.of()));
        assertEquals("file", AppConfig.resolvePlaceholders("${ORGANIZZE_SOURCE:api}", Map.of("ORGANIZZE_SOURCE", "file")));
        assertEquals("", AppConfig.resolvePlaceholders("${MISSING}", Map.of()));
    }

    @Test
    void createObjectMapperShouldSupportLocalDateAndIgnoreUnknownProperties() throws Exception {
        var mapper = AppConfig.createObjectMapper();

        var parsed = mapper.readValue("{\"date\":\"2026-12-25\",\"name\":\"Teste\",\"extra\":123}", SamplePayload.class);
        assertEquals(LocalDate.of(2026, 12, 25), parsed.date());
        assertEquals("Teste", parsed.name());

        var json = mapper.writeValueAsString(parsed);
        assertTrue(json.contains("\"date\":\"2026-12-25\""));
    }
}
