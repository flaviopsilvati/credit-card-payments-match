package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Paths;
import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class StatementFileReaderOrganizzeTests {

    @Autowired
    private StatementFileReaderOrganizze reader;

    @Test
    public void statementFileReaderOrganizzeGivenValidFileShouldProduceTransactionsWithMonthDayDatesIgnoringAnyYear() {
        List<Transaction> result = reader.read(
            Paths.get("src", "test", "resources", "io", "organizze.txt")
        );

        assertEquals(List.of(
            new Transaction(MonthDay.of(11, 11), "27,90"),
            new Transaction(MonthDay.of(11, 12), "11,00"),
            new Transaction(MonthDay.of(11, 12), "17,00"),
            new Transaction(MonthDay.of(11, 12), "100,00"),
            new Transaction(MonthDay.of(11, 12), "100,00"),
            new Transaction(MonthDay.of(11, 13), "15,94"),
            new Transaction(MonthDay.of(11, 13), "12,09")
        ), result);
    }
}
