package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Paths;
import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class StatementFileReaderBradescoTests {

    @Autowired
    private StatementFileReaderBradesco reader;

    @Test
    public void statementFileReaderBradescoGivenValidFileShouldProduceTransactionsOrderedByFileWithMonthDayDates() {
        List<Transaction> result = reader.read(
            Paths.get("src", "test", "resources", "io", "bradesco.txt")
        );

        assertEquals(List.of(
            new Transaction(MonthDay.of(10, 13), "268,27"),
            new Transaction(MonthDay.of(11, 11), "27,90"),
            new Transaction(MonthDay.of(11, 12), "11,00"),
            new Transaction(MonthDay.of(11, 12), "100,00"),
            new Transaction(MonthDay.of(11, 12), "100,00"),
            new Transaction(MonthDay.of(11, 12), "17,00"),
            new Transaction(MonthDay.of(11, 13), "15,94")
        ), result);
    }

    @Test
    public void statementFileReaderBradescoGivenForeignCurrencyTransactionShouldKeepOnlyFinalAmountInReais() {
        List<Transaction> result = reader.read(
            Paths.get("src", "test", "resources", "io", "bradesco-foreign-currency.txt")
        );

        assertEquals(List.of(
            new Transaction(MonthDay.of(9, 22), "30,00"),
            new Transaction(MonthDay.of(9, 23), "78,88"),
            new Transaction(MonthDay.of(9, 23), "352,85")
        ), result);
    }

    @Test
    public void statementFileReaderBradescoGivenNumericMerchantNameShouldKeepPreviousTransactionDate() {
        List<Transaction> result = reader.read(
            Paths.get("src", "test", "resources", "io", "bradesco-numeric-merchant.txt")
        );

        assertEquals(List.of(
            new Transaction(MonthDay.of(12, 5), "642,80"),
            new Transaction(MonthDay.of(12, 5), "44,30"),
            new Transaction(MonthDay.of(12, 5), "20,00")
        ), result);
    }

    @Test
    public void readDetailedShouldExtractDescriptionAmountCentsAndInstallments() {
        List<BradescoEntry> result = reader.readDetailed(
            Paths.get("src", "test", "resources", "io", "bradesco-numeric-merchant.txt")
        );

        assertEquals(List.of(
            new BradescoEntry(MonthDay.of(12, 5), "642,80", 64280L, "SLEEP HOUSE", 1, 6),
            new BradescoEntry(MonthDay.of(12, 5), "44,30", 4430L, "99", null, null),
            new BradescoEntry(MonthDay.of(12, 5), "20,00", 2000L, "12", null, null)
        ), result);
    }

    @Test
    public void readDetailedShouldPreserveForeignCurrencyMerchantDescription() {
        List<BradescoEntry> result = reader.readDetailed(
            Paths.get("src", "test", "resources", "io", "bradesco-foreign-currency.txt")
        );

        assertEquals(List.of(
            new BradescoEntry(MonthDay.of(9, 22), "30,00", 3000L, "CHOCOLATES", null, null),
            new BradescoEntry(MonthDay.of(9, 23), "78,88", 7888L, "MC DONALDS AEP", null, null),
            new BradescoEntry(MonthDay.of(9, 23), "352,85", 35285L, "SONDA AGUA BRANCA", null, null)
        ), result);
    }

    @Test
    public void parseAmountCentsShouldHandleThousandsSeparators() {
        assertEquals(123456L, StatementFileReaderBradesco.parseAmountCents("1.234,56"));
        assertEquals(5L, StatementFileReaderBradesco.parseAmountCents("0,05"));
    }

    @Test
    public void bradescoEntryFormattedDescriptionShouldIncludeInstallmentOnlyWhenPresent() {
        var installment = new BradescoEntry(MonthDay.of(12, 5), "642,80", 64280L, "SLEEP HOUSE", 1, 6);
        var single = new BradescoEntry(MonthDay.of(12, 5), "44,30", 4430L, "99", null, null);

        assertEquals("SLEEP HOUSE (Parcela 01/06)", installment.formattedDescription());
        assertEquals("99", single.formattedDescription());
    }
}
