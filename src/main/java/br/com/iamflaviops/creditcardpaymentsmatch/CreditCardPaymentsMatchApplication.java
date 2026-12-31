package br.com.iamflaviops.creditcardpaymentsmatch;

import br.com.iamflaviops.creditcardpaymentsmatch.config.AppConfig;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionPlanner;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionRunner;
import br.com.iamflaviops.creditcardpaymentsmatch.gemini.GeminiClient;
import br.com.iamflaviops.creditcardpaymentsmatch.gemini.OrganizzeCorrectionEnricher;
import br.com.iamflaviops.creditcardpaymentsmatch.io.BradescoStatementReader;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReader;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderBradesco;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderOrganizze;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementPdfReaderBradesco;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public class CreditCardPaymentsMatchApplication {

	private final BradescoStatementReader bradescoTxtReader;
	private final BradescoStatementReader bradescoPdfReader;
	private final StatementFileReader statementFileReaderOrganizze;
	private final OrganizzeApiProperties organizzeApiProperties;
	private final OrganizzeInteractiveSelector organizzeInteractiveSelector;
	private final OrganizzeStatementMapper organizzeStatementMapper;
	private final OrganizzeCorrectionPlanner organizzeCorrectionPlanner;
	private final OrganizzeCorrectionRunner organizzeCorrectionRunner;
	private final StatementsMatcher matcher;
	private final String bradescoSource;
	private final Path bradescoPdfPath;
	private final Path bradescoTxtPath;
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
			new StatementPdfReaderBradesco(),
			statementFileReaderOrganizze,
			organizzeApiProperties,
			organizzeInteractiveSelector,
			organizzeStatementMapper,
			organizzeCorrectionPlanner,
			organizzeCorrectionRunner,
			matcher,
			"txt",
			Paths.get("src", "main", "resources", "bradesco.pdf"),
			Paths.get("src", "main", "resources", "bradesco.txt"),
			organizzeSource,
			System.out
		);
	}

	public CreditCardPaymentsMatchApplication(
			BradescoStatementReader bradescoTxtReader,
			BradescoStatementReader bradescoPdfReader,
			StatementFileReaderOrganizze statementFileReaderOrganizze,
			OrganizzeApiProperties organizzeApiProperties,
			OrganizzeInteractiveSelector organizzeInteractiveSelector,
			OrganizzeStatementMapper organizzeStatementMapper,
			OrganizzeCorrectionPlanner organizzeCorrectionPlanner,
			OrganizzeCorrectionRunner organizzeCorrectionRunner,
			StatementsMatcher matcher,
			String bradescoSource,
			Path bradescoPdfPath,
			Path bradescoTxtPath,
			String organizzeSource) {
		this(
			bradescoTxtReader,
			bradescoPdfReader,
			statementFileReaderOrganizze,
			organizzeApiProperties,
			organizzeInteractiveSelector,
			organizzeStatementMapper,
			organizzeCorrectionPlanner,
			organizzeCorrectionRunner,
			matcher,
			bradescoSource,
			bradescoPdfPath,
			bradescoTxtPath,
			organizzeSource,
			System.out
		);
	}

	CreditCardPaymentsMatchApplication(
			BradescoStatementReader bradescoTxtReader,
			BradescoStatementReader bradescoPdfReader,
			StatementFileReaderOrganizze statementFileReaderOrganizze,
			OrganizzeApiProperties organizzeApiProperties,
			OrganizzeInteractiveSelector organizzeInteractiveSelector,
			OrganizzeStatementMapper organizzeStatementMapper,
			OrganizzeCorrectionPlanner organizzeCorrectionPlanner,
			OrganizzeCorrectionRunner organizzeCorrectionRunner,
			StatementsMatcher matcher,
			String bradescoSource,
			Path bradescoPdfPath,
			Path bradescoTxtPath,
			String organizzeSource,
			PrintStream output) {
		this.bradescoTxtReader = bradescoTxtReader;
		this.bradescoPdfReader = bradescoPdfReader;
		this.statementFileReaderOrganizze = statementFileReaderOrganizze;
		this.organizzeApiProperties = organizzeApiProperties;
		this.organizzeInteractiveSelector = organizzeInteractiveSelector;
		this.organizzeStatementMapper = organizzeStatementMapper;
		this.organizzeCorrectionPlanner = organizzeCorrectionPlanner;
		this.organizzeCorrectionRunner = organizzeCorrectionRunner;
		this.matcher = matcher;
		this.bradescoSource = bradescoSource;
		this.bradescoPdfPath = bradescoPdfPath;
		this.bradescoTxtPath = bradescoTxtPath;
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
			new StatementPdfReaderBradesco(),
			new StatementFileReaderOrganizze(),
			organizzeApiProperties,
			organizzeInteractiveSelector,
			organizzeStatementMapper,
			planner,
			runner,
			new StatementsMatcher(),
			config.bradescoSource(),
			Paths.get(config.bradescoPdfPath()),
			Paths.get(config.bradescoTxtPath()),
			config.organizzeSource()
		);

		app.run();
	}

	public void run() {
		if ("file".equalsIgnoreCase(organizzeSource)) {
			output.println("Reading Organizze entries from file fallback: src/main/resources/organizze.txt");
			var statementOrganizze = statementFileReaderOrganizze.read(
				Paths.get("src", "main", "resources", "organizze.txt")
			);
			var bradescoInput = resolveBradescoInput();
			var statementBradesco = bradescoInput.reader().read(bradescoInput.path());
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

		var bradescoInput = resolveBradescoInput();
		List<BradescoEntry> bradescoEntries = bradescoInput.reader().readDetailed(bradescoInput.path());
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

	private BradescoInput resolveBradescoInput() {
		if ("txt".equalsIgnoreCase(bradescoSource)) {
			output.println("Reading Bradesco statement from text fallback: " + bradescoTxtPath);
			return new BradescoInput(bradescoTxtReader, bradescoTxtPath);
		}

		if (!"pdf".equalsIgnoreCase(bradescoSource)) {
			throw new IllegalArgumentException(
				"Invalid value for bradesco.source: '" + bradescoSource + "'. Expected 'pdf' or 'txt'."
			);
		}

		if (Files.exists(bradescoPdfPath)) {
			output.println("Reading Bradesco statement from PDF: " + bradescoPdfPath);
			return new BradescoInput(bradescoPdfReader, bradescoPdfPath);
		}

		if (Files.exists(bradescoTxtPath)) {
			output.println("Bradesco PDF not found at " + bradescoPdfPath
				+ "; falling back to text file: " + bradescoTxtPath);
			return new BradescoInput(bradescoTxtReader, bradescoTxtPath);
		}

		throw new IllegalStateException(
			"Neither Bradesco PDF (" + bradescoPdfPath + ") nor fallback text file (" + bradescoTxtPath + ") was found."
		);
	}

	private record BradescoInput(BradescoStatementReader reader, Path path) {
	}
}
