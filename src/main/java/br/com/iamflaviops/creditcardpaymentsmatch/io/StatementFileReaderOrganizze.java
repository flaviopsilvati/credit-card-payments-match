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
import java.util.Objects;
import java.util.regex.Pattern;

@Component
public class StatementFileReaderOrganizze implements StatementFileReader {

    private static final Pattern DATE_PATTERN = Pattern.compile("(\\d{1,2})/(\\d{1,2})(?:/(\\d{2}))?");

    private final Logger logger = LoggerFactory.getLogger(StatementFileReaderOrganizze.class);

    @Override
    public List<Transaction> read(Path path) {
        try (var reader = Files.newBufferedReader(path)) {
            var lines = reader.lines()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(StringUtils::hasLength)
                .toList();

            var transactions = new ArrayList<Transaction>();
            MonthDay pendingDate = null;

            for (var line : lines) {
                logger.info("Line -> {}", line);

                var dateMatcher = DATE_PATTERN.matcher(line);
                if (dateMatcher.matches()) {
                    var day = Integer.parseInt(dateMatcher.group(1));
                    var month = Integer.parseInt(dateMatcher.group(2));
                    pendingDate = MonthDay.of(month, day);
                } else if (line.startsWith("-")) {
                    var amount = line.split("-")[1];
                    transactions.add(new Transaction(pendingDate, amount));
                }
            }

            return transactions;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
