package br.com.iamflaviops.creditcardpaymentsmatch.matcher;

import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
public class StatementsMatcherTests {

    @Autowired
    private StatementsMatcher matcher;

    @Test
    public void statementsMatcherGivenTwoIdenticalStatementsShouldReportNoDifferences() {
        List<Transaction> statement1 = List.of(
            new Transaction(MonthDay.of(11, 1), "10,00"),
            new Transaction(MonthDay.of(11, 2), "100,00"),
            new Transaction(MonthDay.of(11, 3), "100,00"),
            new Transaction(MonthDay.of(11, 4), "27,90"),
            new Transaction(MonthDay.of(11, 5), "27,90")
        );

        List<Transaction> statement2 = List.of(
            new Transaction(MonthDay.of(11, 20), "10,00"),
            new Transaction(MonthDay.of(11, 21), "100,00"),
            new Transaction(MonthDay.of(11, 22), "100,00"),
            new Transaction(MonthDay.of(11, 23), "27,90"),
            new Transaction(MonthDay.of(11, 24), "27,90")
        );

        List<String> notMatchingValues = matcher.matchStatements(statement1, statement2);

        assertTrue(notMatchingValues.isEmpty());
    }

    @Test
    public void statementsMatcherGivenAmountWithDifferentCountsShouldReportOneLineDatedByEarliestOccurrence() {
        List<Transaction> statement1 = List.of(
            new Transaction(MonthDay.of(11, 5), "100,00"),
            new Transaction(MonthDay.of(11, 6), "100,00")
        );

        List<Transaction> statement2 = List.of(
            new Transaction(MonthDay.of(11, 7), "100,00")
        );

        List<String> notMatchingValues = matcher.matchStatements(statement1, statement2);

        assertEquals(1, notMatchingValues.size());
        assertTrue(notMatchingValues.get(0).contains("05/11"));
        assertTrue(notMatchingValues.get(0).contains("100,00"));
        assertTrue(notMatchingValues.get(0).contains("different counts"));
    }

    @Test
    public void statementsMatcherGivenAmountOnlyInOneStatementShouldProduceOneLinePerTransaction() {
        List<Transaction> statement1 = List.of();

        List<Transaction> statement2 = List.of(
            new Transaction(MonthDay.of(11, 3), "27,90"),
            new Transaction(MonthDay.of(11, 20), "27,90")
        );

        List<String> notMatchingValues = matcher.matchStatements(statement1, statement2);

        assertEquals(2, notMatchingValues.size());
        assertTrue(notMatchingValues.get(0).contains("03/11"));
        assertTrue(notMatchingValues.get(0).contains("27,90"));
        assertTrue(notMatchingValues.get(0).contains("Found only in Organizze"));
        assertTrue(notMatchingValues.get(1).contains("20/11"));
        assertTrue(notMatchingValues.get(1).contains("27,90"));
        assertTrue(notMatchingValues.get(1).contains("Found only in Organizze"));
    }

    @Test
    public void statementsMatcherGivenMixedDiscrepanciesShouldReturnResultsSortedByMonthAndDay() {
        List<Transaction> statement1 = List.of(
            new Transaction(MonthDay.of(11, 5), "100,00"),
            new Transaction(MonthDay.of(11, 6), "100,00")
        );

        List<Transaction> statement2 = List.of(
            new Transaction(MonthDay.of(11, 7), "100,00"),
            new Transaction(MonthDay.of(11, 3), "27,90"),
            new Transaction(MonthDay.of(11, 20), "27,90")
        );

        List<String> notMatchingValues = matcher.matchStatements(statement1, statement2);

        assertEquals(3, notMatchingValues.size());
        assertTrue(notMatchingValues.get(0).contains("03/11"));
        assertTrue(notMatchingValues.get(0).contains("Found only in Organizze"));
        assertTrue(notMatchingValues.get(1).contains("05/11"));
        assertTrue(notMatchingValues.get(1).contains("different counts"));
        assertTrue(notMatchingValues.get(2).contains("20/11"));
        assertTrue(notMatchingValues.get(2).contains("Found only in Organizze"));
    }
}
