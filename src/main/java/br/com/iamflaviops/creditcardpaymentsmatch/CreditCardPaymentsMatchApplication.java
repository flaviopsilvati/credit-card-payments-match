package br.com.iamflaviops.creditcardpaymentsmatch;

import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionPlanner;
import br.com.iamflaviops.creditcardpaymentsmatch.correction.OrganizzeCorrectionRunner;
import br.com.iamflaviops.creditcardpaymentsmatch.gemini.GeminiApiProperties;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReader;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderBradesco;
import br.com.iamflaviops.creditcardpaymentsmatch.io.StatementFileReaderOrganizze;
import br.com.iamflaviops.creditcardpaymentsmatch.matcher.StatementsMatcher;
import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeApiProperties;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeInteractiveSelector;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeStatementMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;

@SpringBootApplication
@EnableConfigurationProperties({OrganizzeApiProperties.class, GeminiApiProperties.class})
public class CreditCardPaymentsMatchApplication {

	public static void main(String[] args) {
		SpringApplication.run(CreditCardPaymentsMatchApplication.class, args);
	}

	private final Logger logger = LoggerFactory.getLogger(CreditCardPaymentsMatchApplication.class);

	private final StatementFileReaderBradesco statementFileReaderBradesco;

	private final StatementFileReader statementFileReaderOrganizze;

	private final OrganizzeApiProperties organizzeApiProperties;

	private final OrganizzeInteractiveSelector organizzeInteractiveSelector;

	private final OrganizzeStatementMapper organizzeStatementMapper;

	private final OrganizzeCorrectionPlanner organizzeCorrectionPlanner;

	private final OrganizzeCorrectionRunner organizzeCorrectionRunner;

	private final StatementsMatcher matcher;

	private final String organizzeSource;

	public CreditCardPaymentsMatchApplication(
			StatementFileReaderBradesco statementFileReaderBradesco,
			StatementFileReaderOrganizze statementFileReaderOrganizze,
			OrganizzeApiProperties organizzeApiProperties,
			OrganizzeInteractiveSelector organizzeInteractiveSelector,
			OrganizzeStatementMapper organizzeStatementMapper,
			OrganizzeCorrectionPlanner organizzeCorrectionPlanner,
			OrganizzeCorrectionRunner organizzeCorrectionRunner,
			StatementsMatcher matcher,
			@Value("${organizze.source:api}") String organizzeSource) {
		this.statementFileReaderBradesco = statementFileReaderBradesco;
		this.statementFileReaderOrganizze = statementFileReaderOrganizze;
		this.organizzeApiProperties = organizzeApiProperties;
		this.organizzeInteractiveSelector = organizzeInteractiveSelector;
		this.organizzeStatementMapper = organizzeStatementMapper;
		this.organizzeCorrectionPlanner = organizzeCorrectionPlanner;
		this.organizzeCorrectionRunner = organizzeCorrectionRunner;
		this.matcher = matcher;
		this.organizzeSource = organizzeSource;
	}

	@Bean(name = "terminalReader", destroyMethod = "")
	public static BufferedReader terminalReader() {
		return new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
	}

	@Bean
	@ConditionalOnProperty(name = "app.runner.enabled", havingValue = "true", matchIfMissing = true)
	public CommandLineRunner commandLineRunner() {
		return args -> {
			var bradescoPath = Paths.get("src", "main", "resources", "bradesco.txt");

			if ("file".equalsIgnoreCase(organizzeSource)) {
				logger.info("Reading Organizze entries from file fallback: src/main/resources/organizze.txt");
				var statementOrganizze = statementFileReaderOrganizze.read(
					Paths.get("src", "main", "resources", "organizze.txt")
				);
				var statementBradesco = statementFileReaderBradesco.read(bradescoPath);
				var result = matcher.matchStatements(statementBradesco, statementOrganizze);
				logger.info("---------Results---------");
				result.forEach(logger::info);
				return;
			}

			if (!"api".equalsIgnoreCase(organizzeSource)) {
				throw new IllegalArgumentException(
					"Invalid value for organizze.source: '" + organizzeSource + "'. Expected 'api' or 'file'."
				);
			}

			organizzeApiProperties.validate();
			var invoice = organizzeInteractiveSelector.selectInvoice();
			logger.info("Loaded {} transactions from Organizze invoice {} (due {})",
				invoice.transactions() == null ? 0 : invoice.transactions().size(),
				invoice.id(),
				invoice.date());

			var bradescoEntries = statementFileReaderBradesco.readDetailed(bradescoPath);
			var statementBradesco = bradescoEntries.stream()
				.map(BradescoEntry::toTransaction)
				.toList();
			var statementOrganizze = organizzeStatementMapper.toTransactions(invoice);

			var result = matcher.matchStatements(statementBradesco, statementOrganizze);
			logger.info("---------Results---------");
			result.forEach(logger::info);

			var plan = organizzeCorrectionPlanner.plan(bradescoEntries, invoice);
			organizzeCorrectionRunner.proposeAndApply(plan, invoice.transactions());
		};
	}
}
