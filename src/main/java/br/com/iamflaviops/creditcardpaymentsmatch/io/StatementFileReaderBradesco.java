package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
public class StatementFileReaderBradesco implements StatementFileReader {

    private static final Map<String, Integer> MONTHS = Map.ofEntries(
        Map.entry("JAN", 1), Map.entry("FEV", 2), Map.entry("MAR", 3), Map.entry("ABR", 4),
        Map.entry("MAI", 5), Map.entry("JUN", 6), Map.entry("JUL", 7), Map.entry("AGO", 8),
        Map.entry("SET", 9), Map.entry("OUT", 10), Map.entry("NOV", 11), Map.entry("DEZ", 12)
    );

    private final Logger logger = LoggerFactory.getLogger(StatementFileReaderBradesco.class);

    @Override
    public List<Transaction> read(Path path) {
        try (var reader = Files.newBufferedReader(path)) {
            var lines = reader.lines()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(StringUtils::hasLength)
                .toList();

            var transactions = new ArrayList<Transaction>();
            String pendingDay = null;
            String pendingMonth = null;
            var skipNextAmount = false;

            for (var line : lines) {
                logger.info("Line -> {}", line);

                if (line.matches("\\d{1,2}")) {
                    pendingDay = line;
                } else if (MONTHS.containsKey(line)) {
                    pendingMonth = line;
                } else if (switch (line) {
                    case "SALDO ANTERIOR", "PAGTO. POR DEB EM C/C" -> true;
                    default -> false;
                }) {
                    skipNextAmount = true;
                } else if (line.contains(",")) {
                    if (skipNextAmount) {
                        skipNextAmount = false;
                    } else {
                        var date = MonthDay.of(MONTHS.get(pendingMonth), Integer.parseInt(pendingDay));
                        transactions.add(new Transaction(date, line));
                    }
                }
            }

            return transactions;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
