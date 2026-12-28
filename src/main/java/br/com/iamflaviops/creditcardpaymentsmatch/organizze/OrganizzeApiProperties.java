package br.com.iamflaviops.creditcardpaymentsmatch.organizze;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties(prefix = "organizze.api")
public class OrganizzeApiProperties {

    private String baseUrl = "https://api.organizze.com.br/rest/v2";
    private String email;
    private String key;
    private String userAgent;
    private int invoiceLookbackMonths = 12;
    private int invoiceLookaheadMonths = 2;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public int getInvoiceLookbackMonths() {
        return invoiceLookbackMonths;
    }

    public void setInvoiceLookbackMonths(int invoiceLookbackMonths) {
        this.invoiceLookbackMonths = invoiceLookbackMonths;
    }

    public int getInvoiceLookaheadMonths() {
        return invoiceLookaheadMonths;
    }

    public void setInvoiceLookaheadMonths(int invoiceLookaheadMonths) {
        this.invoiceLookaheadMonths = invoiceLookaheadMonths;
    }

    public String resolvedUserAgent() {
        if (StringUtils.hasText(userAgent)) {
            return userAgent.trim();
        }
        return "credit-card-payments-match/1.0 (" + email.trim() + ")";
    }

    public String normalizedBaseUrl() {
        var trimmed = baseUrl == null ? "" : baseUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    public void validate() {
        if (!StringUtils.hasText(baseUrl)) {
            throw new OrganizzeApiException("organizze.api.base-url must not be blank.");
        }
        if (!StringUtils.hasText(email) || !StringUtils.hasText(key)) {
            throw new OrganizzeApiException(
                "Missing Organizze API credentials. Set ORGANIZZE_EMAIL and ORGANIZZE_API_KEY "
                    + "environment variables (or configure organizze.api.email / organizze.api.key "
                    + "in src/main/resources/application-local.yml)."
            );
        }
    }
}
