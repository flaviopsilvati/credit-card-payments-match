package br.com.iamflaviops.creditcardpaymentsmatch.gemini;

import java.util.List;
import java.util.Map;

public record CorrectionSuggestions(
    Map<Integer, CreateSuggestion> byActionIndex,
    List<String> hints
) {
    public record CreateSuggestion(
        String suggestedDescription,
        Long suggestedCategoryId,
        String reason
    ) {
    }

    public static CorrectionSuggestions empty() {
        return new CorrectionSuggestions(Map.of(), List.of());
    }

    public boolean isEmpty() {
        return byActionIndex.isEmpty() && hints.isEmpty();
    }
}
