package br.com.iamflaviops.creditcardpaymentsmatch.config;

import br.com.iamflaviops.creditcardpaymentsmatch.gemini.GeminiApiProperties;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AppConfig {

    private static final String DEFAULT_CONFIG = "application.yml";
    private static final String LOCAL_CONFIG = "application-local.yml";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");

    private final String bradescoSource;
    private final String bradescoPdfPath;
    private final String bradescoTxtPath;
    private final String organizzeSource;
    private final OrganizzeApiProperties organizzeApiProperties;
    private final GeminiApiProperties geminiApiProperties;

    private AppConfig(
            String bradescoSource,
            String bradescoPdfPath,
            String bradescoTxtPath,
            String organizzeSource,
            OrganizzeApiProperties organizzeApiProperties,
            GeminiApiProperties geminiApiProperties) {
        this.bradescoSource = bradescoSource;
        this.bradescoPdfPath = bradescoPdfPath;
        this.bradescoTxtPath = bradescoTxtPath;
        this.organizzeSource = organizzeSource;
        this.organizzeApiProperties = organizzeApiProperties;
        this.geminiApiProperties = geminiApiProperties;
    }

    public String bradescoSource() {
        return bradescoSource;
    }

    public String bradescoPdfPath() {
        return bradescoPdfPath;
    }

    public String bradescoTxtPath() {
        return bradescoTxtPath;
    }

    public String organizzeSource() {
        return organizzeSource;
    }

    public OrganizzeApiProperties organizzeApiProperties() {
        return organizzeApiProperties;
    }

    public GeminiApiProperties geminiApiProperties() {
        return geminiApiProperties;
    }

    public static ObjectMapper createObjectMapper() {
        return new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    public static AppConfig load() {
        return load(AppConfig.class.getClassLoader(), System.getenv());
    }

    public static AppConfig load(ClassLoader classLoader, Map<String, String> env) {
        var merged = new LinkedHashMap<String, Object>();
        mergeYamlResource(classLoader, DEFAULT_CONFIG, merged);
        mergeYamlResource(classLoader, LOCAL_CONFIG, merged);
        return fromMap(merged, env);
    }

    static AppConfig fromMap(Map<String, Object> root, Map<String, String> env) {
        var bradescoSource = resolveEnvOverride(env, "BRADESCO_SOURCE", getString(root, env, "bradesco.source", "pdf"));
        var bradescoPdfPath = resolveEnvOverride(env, "BRADESCO_PDF_PATH", getString(root, env, "bradesco.pdf-path", "src/main/resources/bradesco.pdf"));
        var bradescoTxtPath = resolveEnvOverride(env, "BRADESCO_TXT_PATH", getString(root, env, "bradesco.txt-path", "src/main/resources/bradesco.txt"));
        var source = resolveEnvOverride(env, "ORGANIZZE_SOURCE", getString(root, env, "organizze.source", "api"));

        var organizze = new OrganizzeApiProperties();
        organizze.setBaseUrl(getString(root, env, "organizze.api.base-url", organizze.getBaseUrl()));
        organizze.setEmail(resolveEnvOverride(env, "ORGANIZZE_EMAIL", getString(root, env, "organizze.api.email", "")));
        organizze.setKey(resolveEnvOverride(env, "ORGANIZZE_API_KEY", getString(root, env, "organizze.api.key", "")));
        organizze.setUserAgent(resolveEnvOverride(env, "ORGANIZZE_USER_AGENT", getString(root, env, "organizze.api.user-agent", "")));
        organizze.setInvoiceLookbackMonths(getInt(root, env, "organizze.api.invoice-lookback-months", organizze.getInvoiceLookbackMonths()));
        organizze.setInvoiceLookaheadMonths(getInt(root, env, "organizze.api.invoice-lookahead-months", organizze.getInvoiceLookaheadMonths()));

        var gemini = new GeminiApiProperties();
        var enabledRaw = resolveEnvOverride(env, "GEMINI_ENABLED", getString(root, env, "gemini.api.enabled", String.valueOf(gemini.isEnabled())));
        gemini.setEnabled(Boolean.parseBoolean(enabledRaw));
        gemini.setBaseUrl(getString(root, env, "gemini.api.base-url", gemini.getBaseUrl()));
        gemini.setKey(resolveEnvOverride(env, "GEMINI_API_KEY", getString(root, env, "gemini.api.key", "")));
        gemini.setModel(resolveEnvOverride(env, "GEMINI_MODEL", getString(root, env, "gemini.api.model", gemini.getModel())));
        gemini.setFallbackModel(resolveEnvOverride(env, "GEMINI_FALLBACK_MODEL", getString(root, env, "gemini.api.fallback-model", gemini.getFallbackModel())));
        gemini.setTimeoutSeconds(getInt(root, env, "gemini.api.timeout-seconds", gemini.getTimeoutSeconds()));

        return new AppConfig(bradescoSource, bradescoPdfPath, bradescoTxtPath, source, organizze, gemini);
    }

    private static void mergeYamlResource(ClassLoader classLoader, String resourceName, Map<String, Object> target) {
        try (InputStream stream = classLoader.getResourceAsStream(resourceName)) {
            if (stream == null) {
                return;
            }
            var yaml = new Yaml();
            Object loaded = yaml.load(stream);
            if (loaded instanceof Map<?, ?> map) {
                deepMerge(target, map);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read configuration resource: " + resourceName, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void deepMerge(Map<String, Object> target, Map<?, ?> source) {
        for (var entry : source.entrySet()) {
            var key = String.valueOf(entry.getKey());
            var value = entry.getValue();
            if (value instanceof Map<?, ?> sourceNested && target.get(key) instanceof Map<?, ?> targetNested) {
                deepMerge((Map<String, Object>) targetNested, sourceNested);
            } else if (value instanceof Map<?, ?> sourceNested) {
                var copy = new LinkedHashMap<String, Object>();
                deepMerge(copy, sourceNested);
                target.put(key, copy);
            } else {
                target.put(key, value);
            }
        }
    }

    private static String getString(Map<String, Object> root, Map<String, String> env, String path, String defaultValue) {
        Object raw = lookup(root, path);
        if (raw == null) {
            return defaultValue;
        }
        return resolvePlaceholders(String.valueOf(raw), env);
    }

    private static int getInt(Map<String, Object> root, Map<String, String> env, String path, int defaultValue) {
        var value = getString(root, env, path, null);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer value for config '" + path + "': '" + value + "'", e);
        }
    }

    private static Object lookup(Map<String, Object> root, String path) {
        Object current = root;
        for (var part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private static String resolveEnvOverride(Map<String, String> env, String envKey, String fallback) {
        if (env == null) {
            return fallback;
        }
        var envValue = env.get(envKey);
        return (envValue != null && !envValue.isBlank()) ? envValue : fallback;
    }

    static String resolvePlaceholders(String input, Map<String, String> env) {
        var matcher = PLACEHOLDER.matcher(input);
        var result = new StringBuilder();
        while (matcher.find()) {
            var envKey = matcher.group(1);
            var defaultValue = matcher.group(2) != null ? matcher.group(2) : "";
            var resolved = (env != null && env.containsKey(envKey) && env.get(envKey) != null)
                ? env.get(envKey)
                : defaultValue;
            matcher.appendReplacement(result, Matcher.quoteReplacement(resolved));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
