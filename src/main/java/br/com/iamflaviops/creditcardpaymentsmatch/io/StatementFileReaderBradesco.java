package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

@Component
public class StatementFileReaderBradesco implements StatementFileReader {

    private static final Map<String, Integer> MONTHS = Map.ofEntries(
        Map.entry("JAN", 1), Map.entry("FEV", 2), Map.entry("MAR", 3), Map.entry("ABR", 4),
        Map.entry("MAI", 5), Map.entry("JUN", 6), Map.entry("JUL", 7), Map.entry("AGO", 8),
        Map.entry("SET", 9), Map.entry("OUT", 10), Map.entry("NOV", 11), Map.entry("DEZ", 12)
    );

    private static final Pattern FOREIGN_AMOUNT = Pattern.compile("[A-Z]{3} [\\d.]+,\\d{2}");

    private static final Pattern EXCHANGE_RATE = Pattern.compile("\\d+,\\d{4}");

    private static final Pattern INSTALLMENT = Pattern.compile("Parcela\\s+(\\d{1,2})/(\\d{1,2})", Pattern.CASE_INSENSITIVE);

    private final Logger logger = LoggerFactory.getLogger(StatementFileReaderBradesco.class);

    @Override
    public List<Transaction> read(Path path) {
        return readDetailed(path).stream()
            .map(BradescoEntry::toTransaction)
            .toList();
    }

    public List<BradescoEntry> readDetailed(Path path) {
        try (var reader = Files.newBufferedReader(path)) {
            var lines = reader.lines()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(StringUtils::hasLength)
                .toList();

            var entries = new ArrayList<BradescoEntry>();
            String pendingDay = null;
            String pendingMonth = null;
            String pendingDescription = null;
            Integer pendingInstallment = null;
            Integer pendingTotalInstallments = null;
            var skipNextAmount = false;
            var inForeignBlock = false;

            for (int i = 0; i < lines.size(); i++) {
                var line = lines.get(i);
                logger.info("Line -> {}", line);

                if (line.matches("\\d{1,2}") && i + 1 < lines.size() && MONTHS.containsKey(lines.get(i + 1))) {
                    pendingDay = line;
                } else if (MONTHS.containsKey(line)) {
                    pendingMonth = line;
                } else if (switch (line) {
                    case "SALDO ANTERIOR", "PAGTO. POR DEB EM C/C" -> true;
                    default -> false;
                }) {
                    skipNextAmount = true;
                    pendingDescription = null;
                    pendingInstallment = null;
                    pendingTotalInstallments = null;
                } else if (FOREIGN_AMOUNT.matcher(line).matches()) {
                    inForeignBlock = true;
                } else if (line.contains(",")) {
                    if (skipNextAmount) {
                        skipNextAmount = false;
                    } else if (inForeignBlock) {
                        inForeignBlock = !EXCHANGE_RATE.matcher(line).matches();
                    } else {
                        var date = MonthDay.of(MONTHS.get(pendingMonth), Integer.parseInt(pendingDay));
                        var description = pendingDescription != null ? pendingDescription : "Compra Bradesco";
                        entries.add(new BradescoEntry(
                            date,
                            line,
                            parseAmountCents(line),
                            description,
                            pendingInstallment,
                            pendingTotalInstallments
                        ));
                        pendingDescription = null;
                        pendingInstallment = null;
                        pendingTotalInstallments = null;
                    }
                } else {
                    var installmentMatcher = INSTALLMENT.matcher(line);
                    if (installmentMatcher.matches()) {
                        pendingInstallment = Integer.parseInt(installmentMatcher.group(1));
                        pendingTotalInstallments = Integer.parseInt(installmentMatcher.group(2));
                    } else {
                        pendingDescription = line;
                    }
                }
            }

            return entries;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    static long parseAmountCents(String ptBrAmount) {
        var normalized = ptBrAmount.trim().replace(".", "").replace(",", ".");
        return new BigDecimal(normalized).movePointRight(2).longValueExact();
    }
}
