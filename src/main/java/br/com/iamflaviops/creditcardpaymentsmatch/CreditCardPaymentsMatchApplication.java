package br.com.iamflaviops.creditcardpaymentsmatch;

import br.com.iamflaviops.creditcardpaymentsmatch.config.AppConfig;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionPlanner;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionRunner;
import br.com.iamflaviops.creditcardpaymentsmatch.gemini.GeminiClient;
import br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReader;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderBradesco;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderOrganizze;
import br.com.iamflaviops.creditcardpaymentsmatch.matcher.StatementsMatcher;
import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiClient;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiProperties;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInteractiveSelector;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeStatementMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;

public class CreditCardPaymentsMatchApplication {

	private final StatementFileReaderBradesco statementFileReaderBradesco;
	private final StatementFileReader statementFileReaderOrganizze;
	private final OrganizzeApiProperties organizzeApiProperties;
	private final OrganizzeInteractiveSelector organizzeInteractiveSelector;
	private final OrganizzeStatementMapper organizzeStatementMapper;
	private final OrganizzeCorrectionPlanner organizzeCorrectionPlanner;
	private final OrganizzeCorrectionRunner organizzeCorrectionRunner;
	private final StatementsMatcher matcher;
	private final String organizzeSource;
	private final PrintStream output;

	public CreditCardPaymentsMatchApplication(
			StatementFileReaderBradesco statementFileReaderBradesco,
			StatementFileReaderOrganizze statementFileReaderOrganizze,
			OrganizzeApiProperties organizzeApiProperties,
			OrganizzeInteractiveSelector organizzeInteractiveSelector,
			OrganizzeStatementMapper organizzeStatementMapper,
			OrganizzeCorrectionPlanner organizzeCorrectionPlanner,
			OrganizzeCorrectionRunner organizzeCorrectionRunner,
			StatementsMatcher matcher,
			String organizzeSource) {
		this(
			statementFileReaderBradesco,
			statementFileReaderOrganizze,
			organizzeApiProperties,
			organizzeInteractiveSelector,
			organizzeStatementMapper,
			organizzeCorrectionPlanner,
			organizzeCorrectionRunner,
			matcher,
			organizzeSource,
			System.out
		);
	}

	CreditCardPaymentsMatchApplication(
			StatementFileReaderBradesco statementFileReaderBradesco,
			StatementFileReaderOrganizze statementFileReaderOrganizze,
			OrganizzeApiProperties organizzeApiProperties,
			OrganizzeInteractiveSelector organizzeInteractiveSelector,
			OrganizzeStatementMapper organizzeStatementMapper,
			OrganizzeCorrectionPlanner organizzeCorrectionPlanner,
			OrganizzeCorrectionRunner organizzeCorrectionRunner,
			StatementsMatcher matcher,
			String organizzeSource,
			PrintStream output) {
		this.statementFileReaderBradesco = statementFileReaderBradesco;
		this.statementFileReaderOrganizze = statementFileReaderOrganizze;
		this.organizzeApiProperties = organizzeApiProperties;
		this.organizzeInteractiveSelector = organizzeInteractiveSelector;
		this.organizzeStatementMapper = organizzeStatementMapper;
		this.organizzeCorrectionPlanner = organizzeCorrectionPlanner;
		this.organizzeCorrectionRunner = organizzeCorrectionRunner;
		this.matcher = matcher;
		this.organizzeSource = organizzeSource;
		this.output = output;
	}

	public static void main(String[] args) {
		var config = AppConfig.load();
		var objectMapper = AppConfig.createObjectMapper();
		var terminalReader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));

		var organizzeApiProperties = config.organizzeApiProperties();
		var organizzeApiClient = new OrganizzeApiClient(organizzeApiProperties, objectMapper);
		var organizzeInteractiveSelector = new OrganizzeInteractiveSelector(
			organizzeApiClient, organizzeApiProperties, terminalReader
		);
		var organizzeStatementMapper = new OrganizzeStatementMapper();

		var geminiApiProperties = config.geminiApiProperties();
		var geminiClient = new GeminiClient(geminiApiProperties, objectMapper);
		var enricher = new OrganizzeCorrectionEnricher(geminiApiProperties, geminiClient, objectMapper);

		var planner = new OrganizzeCorrectionPlanner();
		var runner = new OrganizzeCorrectionRunner(
			organizzeApiClient, organizzeApiProperties, enricher, terminalReader
		);

		var app = new CreditCardPaymentsMatchApplication(
			new StatementFileReaderBradesco(),
			new StatementFileReaderOrganizze(),
			organizzeApiProperties,
			organizzeInteractiveSelector,
			organizzeStatementMapper,
			planner,
			runner,
			new StatementsMatcher(),
			config.organizzeSource()
		);

		app.run();
	}

	public void run() {
		var bradescoPath = Paths.get("src", "main", "resources", "bradesco.txt");

		if ("file".equalsIgnoreCase(organizzeSource)) {
			output.println("Reading Organizze entries from file fallback: src/main/resources/organizze.txt");
			var statementOrganizze = statementFileReaderOrganizze.read(
				Paths.get("src", "main", "resources", "organizze.txt")
			);
			var statementBradesco = statementFileReaderBradesco.read(bradescoPath);
			var result = matcher.matchStatements(statementBradesco, statementOrganizze);
			output.println("---------Results---------");
			result.forEach(output::println);
			return;
		}

		if (!"api".equalsIgnoreCase(organizzeSource)) {
			throw new IllegalArgumentException(
				"Invalid value for organizze.source: '" + organizzeSource + "'. Expected 'api' or 'file'."
			);
		}

		organizzeApiProperties.validate();
		var invoice = organizzeInteractiveSelector.selectInvoice();
		output.printf("Loaded %d transactions from Organizze invoice %d (due %s)%n",
			invoice.transactions() == null ? 0 : invoice.transactions().size(),
			invoice.id(),
			invoice.date());

		var bradescoEntries = statementFileReaderBradesco.readDetailed(bradescoPath);
		var statementBradesco = bradescoEntries.stream()
			.map(BradescoEntry::toTransaction)
			.toList();
		var statementOrganizze = organizzeStatementMapper.toTransactions(invoice);

		var result = matcher.matchStatements(statementBradesco, statementOrganizze);
		output.println("---------Results---------");
		result.forEach(output::println);

		var plan = organizzeCorrectionPlanner.plan(bradescoEntries, invoice);
		organizzeCorrectionRunner.proposeAndApply(plan, invoice.transactions());
	}
}
