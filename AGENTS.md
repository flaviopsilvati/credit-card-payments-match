# AGENTS.md

Guidance for coding agents working in this repository.

## Project Overview

Pure **Java 17** CLI application (no Spring Boot, no SLF4J/Logback) that reconciles a **Bradesco** credit card statement (`src/main/resources/bradesco.txt`) against an **Organizze** credit card invoice.

- Default source (`organizze.source=api`): reads active credit cards and closed invoices from the **Organizze REST API v2**, interactively prompts for selection, reports discrepancies, builds a deterministic `CREATE`/`DELETE` correction plan, optionally enriches suggestions via **Gemini REST API** (including the last paid invoice as few-shot examples), and applies changes **only after explicit user authorization**.
- Fallback source (`organizze.source=file`): reads `src/main/resources/organizze.txt` via `StatementFileReaderOrganizze` and only reports discrepancies.

## Build, Run & Test Commands

> On macOS, if `/usr/bin/java` fails to locate a runtime, set:
> `export JAVA_HOME=/Library/Java/JavaVirtualMachines/zulu-17.jdk/Contents/Home`

```bash
# Clean compile + all tests (offline-safe; no network or stdin required)
./mvnw -o clean test

# Run a single test class
./mvnw -o test -Dtest=OrganizzeCorrectionRunnerTests

# Run interactively from IntelliJ
# Run CreditCardPaymentsMatchApplication.main() directly (application-local.yml is auto-loaded when present).
```

## Architecture & Packages

Base package: `br.com.iamflaviops.creditcardpaymentsmatch`

- `CreditCardPaymentsMatchApplication`
  - Pure `main(String[] args)` composition root: loads `AppConfig`, creates a shared `ObjectMapper` and a single `BufferedReader` over `System.in`, wires components manually with `new`, and calls `run()`.
- `config/`
  - `AppConfig` — loads `application.yml` from the classpath, auto-merges `application-local.yml` when present (deep merge), resolves `${ENV_VAR:default}` placeholders with environment variables always taking precedence, builds `OrganizzeApiProperties` and `GeminiApiProperties`, and exposes `createObjectMapper()` (`JavaTimeModule`, `FAIL_ON_UNKNOWN_PROPERTIES` disabled, `WRITE_DATES_AS_TIMESTAMPS` disabled).
- `io/`
  - `StatementFileReader` / `StatementFileReaderBradesco` / `StatementFileReaderOrganizze`
  - `StatementFileReaderBradesco.readDetailed(Path)` returns `List<BradescoEntry>` (with `amountCents`, `description`, `installment`, `totalInstallments`); `read(Path)` delegates to it for backwards compatibility.
  - A `\d{1,2}` line in Bradesco statements is only treated as a day header when immediately followed by a month line (`JAN`–`DEZ`), preventing numeric merchant names (e.g., `99`, `12`) from corrupting the date.
  - Foreign currency blocks start at `XXX 00.000,00`, skip intermediate values through the 4-decimal exchange rate (`\d+,\d{4}`), and record the final BRL amount while preserving the merchant description.
  - Statement readers do not log raw statement lines to stdout/logs.
- `model/`
  - `Transaction(MonthDay date, String amount)` — shared matcher contract.
  - `BradescoEntry(MonthDay date, String amount, long amountCents, String description, Integer installment, Integer totalInstallments)`.
- `matcher/`
  - `StatementsMatcher` — compares `List<Transaction>` from Bradesco and Organizze and returns discrepancy lines sorted by `MonthDay`.
- `organizze/`
  - `OrganizzeApiProperties` — binds `organizze.api.*` (`base-url`, `email`, `key`, `user-agent`, `invoice-lookback-months`, `invoice-lookahead-months`). Validates credentials early and derives a mandatory `User-Agent` header when omitted.
  - `OrganizzeApiClient` — uses JDK 17 `java.net.http.HttpClient` + Jackson `ObjectMapper`. Basic Auth (`email:key`). Throws `OrganizzeReadOnlyException` on `403`.
  - `OrganizzeInteractiveSelector` — filters active cards (`!archived`), auto-selects when only 1 active card exists, fetches invoices using explicit `start_date`/`end_date` lookback/lookahead window (avoiding the API's current-calendar-year default), shows only closed invoices (`closingDate < today`), and limits options to the 6 most recent.
  - `OrganizzeStatementMapper` — converts invoice expenses (`amount_cents < 0`) to `Transaction` and provides `formatCents(long)` in `pt-BR` format (`1.234,56`). Positive credits/refunds and `payments` are excluded from matching.
- `correction/`
  - `CorrectionAction` (`sealed interface`: `CreateAction`, `DeleteAction`) and `CorrectionPlan`.
  - `OrganizzeCorrectionPlanner` — deterministic integer-cent planner: resolves years against `invoice.closingDate()` (falling back to `invoice.date()`, handling year boundaries, older installments, and Feb 29), pairs equal amounts by closest date, and emits `CREATE` (Bradesco extras) and `DELETE` (Organizze extras).
  - `OrganizzeCorrectionRunner` — loads categories + last paid invoice transactions (`id != current`, `paymentAmountCents > 0`, `balanceCents <= 0`), wraps Gemini calls in `TerminalProgressIndicator`, displays financial summary/warnings/enrichments, prompts `[s]` apply all / `[i]` review one by one / `[n]` cancel, asks category (`Enter` accepts Gemini suggestion, `0` = no category), aborts immediately on `403` read-only, and re-fetches the invoice after applying changes.
  - `TerminalProgressIndicator` — incremental dot animation with elapsed time in `pt-BR` compatible with IntelliJ Run Console.
- `gemini/`
  - `GeminiApiProperties` — binds `gemini.api.*` (`enabled`, `base-url`, `key`, `model`, `timeout-seconds`). Default model: `gemini-helium`.
  - `GeminiClient` — `POST /v1beta/models/{model}:generateContent` with `x-goog-api-key` header and structured JSON `responseSchema` (no extra SDK dependency).
  - `OrganizzeCorrectionEnricher` — optional enrichment over the deterministic `CorrectionPlan` (clean descriptions, validated `categoryId` suggestions using matched entries from the current invoice + deduplicated entries from the last paid invoice up to 40, and diagnostic `hints`). Discards invalid indices/non-`CREATE` suggestions/unknown category IDs and degrades gracefully to `CorrectionSuggestions.empty()` on errors.

## Critical Safety Invariants

1. **No LLM financial math**: Gemini never adds, removes, or changes action counts, `amountCents`, dates, or transaction IDs. Always preserve `organizzeTotalCents + sum(action.deltaCents()) == bradescoTotalCents`.
2. **Single-occurrence scope**: Never send `update_future`, `update_all`, or `installments_attributes` when mutating Organizze transactions. Pin created entries via `credit_card_id` + `credit_card_invoice_id`.
3. **Explicit authorization**: Never execute `POST`/`DELETE` on Organizze without interactive confirmation (`s`/`i`); treat EOF as cancel (`n`).
4. **Secrets & gitignore**: Never commit API keys or personal statement files. `src/main/resources/**.txt` and `src/main/resources/application-local.yml` are gitignored. Never log API keys, raw statement lines, or read `application-local.yml` unless explicitly requested.
5. **Minimal dependencies**: Runtime uses only JDK 17 (`java.net.http.HttpClient`), `jackson-databind`, `jackson-datatype-jsr310`, and `snakeyaml`. Tests use `junit-jupiter` and `mockito-core`. Do not re-introduce Spring Boot or add JaCoCo unless requested.

## Testing Conventions

- Tests must run completely offline without hitting real APIs or blocking on `stdin`.
- HTTP clients (`OrganizzeApiClient`, `GeminiClient`) expose package-private constructors accepting `HttpClient` for Mockito-based unit tests.
- Interactive terminal classes (`OrganizzeInteractiveSelector`, `OrganizzeCorrectionRunner`) expose package-private constructors accepting `BufferedReader`/`PrintStream` (and `Clock` where date-dependent).
- When using Mockito to change a stub after `.thenThrow(...)`, use `doReturn(...).when(...)` to avoid triggering the previous throw.
- Current test suite: 83 tests across 13 classes (`./mvnw -o clean test`).
