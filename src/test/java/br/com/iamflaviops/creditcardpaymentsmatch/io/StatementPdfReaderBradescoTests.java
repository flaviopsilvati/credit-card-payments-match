package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.MonthDay;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class StatementPdfReaderBradescoTests {

    private final StatementPdfReaderBradesco reader = new StatementPdfReaderBradesco();

    @TempDir
    Path tempDir;

    @Test
    void readDetailedShouldParseMultiPageBradescoInvoiceIgnoringSidebarAndCredits() throws IOException {
        Path pdf = tempDir.resolve("bradesco-sample.pdf");
        try (var doc = new PDDocument()) {
            // Page 1: summary only
            var p1 = new PDPage(PDRectangle.A4);
            doc.addPage(p1);
            try (var cs = new PDPageContentStream(doc, p1)) {
                drawText(cs, 40, 780, "Fatura Mensal");
                drawText(cs, 40, 740, "Resumo da fatura");
                drawText(cs, 40, 720, "(+)Compras/Debitos 1.076,37");
            }

            // Page 2: Lançamentos table on left + sidebar on right
            var p2 = new PDPage(PDRectangle.A4);
            doc.addPage(p2);
            try (var cs = new PDPageContentStream(doc, p2)) {
                drawText(cs, 40, 770, "Lancamentos");
                drawText(cs, 380, 770, "Limites");

                // Header
                drawText(cs, 40, 750, "Data");
                drawText(cs, 80, 750, "Historico de Lancamentos");
                drawText(cs, 210, 750, "Cidade");
                drawText(cs, 270, 750, "US$");
                drawText(cs, 295, 750, "Cotacao");
                drawText(cs, 335, 750, "R$");
                drawText(cs, 380, 750, "Compras R$ 44.900,00");

                // Credit/payment line (must be ignored)
                drawText(cs, 40, 730, "25/11");
                drawText(cs, 80, 730, "PAGTO. POR DEB EM C/C");
                drawText(cs, 320, 730, "6.777,96 -");
                drawText(cs, 380, 730, "15/12/2026 99,99");

                // Cardholder header 1
                drawText(cs, 40, 712, "TITULAR DA CONTA Cartao 4066 XXXX XXXX 3788");

                // Wrapped description and wrapped city
                drawText(cs, 40, 694, "19/11");
                drawText(cs, 80, 694, "MINUTO PA");
                drawText(cs, 210, 694, "SAO");
                drawText(cs, 328, 694, "144,27");
                drawText(cs, 80, 682, "0707@@@@@@@@");
                drawText(cs, 210, 682, "PAULO@@@");

                // Numeric merchant name
                drawText(cs, 40, 664, "05/12");
                drawText(cs, 80, 664, "99");
                drawText(cs, 210, 664, "SAO PAULO");
                drawText(cs, 332, 664, "44,30");

                // Installment with space
                drawText(cs, 40, 646, "05/12");
                drawText(cs, 80, 646, "SLEEP HOUSE 01/06");
                drawText(cs, 210, 646, "SAO PAULO");
                drawText(cs, 328, 646, "642,80");

                // Subtotal card 1
                drawText(cs, 40, 628, "Total para TITULAR DA CONTA");
                drawText(cs, 328, 628, "831,37");

                // Cardholder header 2
                drawText(cs, 40, 610, "TITULAR DA CONTA Cartao 4066 XXXX XXXX 2286");

                // Glued installment token
                drawText(cs, 40, 592, "25/09");
                drawText(cs, 80, 592, "INTI *TOMORROWLAND03/03");
                drawText(cs, 210, 592, "SAO PAULO");
                drawText(cs, 328, 592, "100,00");

                drawText(cs, 40, 560, "Mensagem Importante");
                drawText(cs, 40, 545, "01/01 TEXTO DE RODAPE 999,99");
            }

            // Page 3: continuation without repeated header, with top page header like real Bradesco PDF
            var p3 = new PDPage(PDRectangle.A4);
            doc.addPage(p3);
            try (var cs = new PDPageContentStream(doc, p3)) {
                drawText(cs, 40, 810, "Fatura Mensal");
                drawText(cs, 480, 795, "Pagina 3 de 3");

                // Foreign currency row
                drawText(cs, 40, 770, "07/12");
                drawText(cs, 80, 770, "HOTEL EXT");
                drawText(cs, 210, 770, "MIAMI");
                drawText(cs, 270, 770, "25,00");
                drawText(cs, 295, 770, "5,8000");
                drawText(cs, 328, 770, "145,00");

                drawText(cs, 40, 750, "Total para TITULAR DA CONTA");
                drawText(cs, 328, 750, "245,00");

                drawText(cs, 40, 732, "Total da fatura em real");
                drawText(cs, 322, 732, "1.076,37");
            }

            doc.save(pdf.toFile());
        }

        List<BradescoEntry> result = reader.readDetailed(pdf);

        assertEquals(List.of(
            new BradescoEntry(MonthDay.of(11, 19), "144,27", 14427L, "MINUTO PA 0707@@@@@@@@", null, null),
            new BradescoEntry(MonthDay.of(12, 5), "44,30", 4430L, "99", null, null),
            new BradescoEntry(MonthDay.of(12, 5), "642,80", 64280L, "SLEEP HOUSE", 1, 6),
            new BradescoEntry(MonthDay.of(9, 25), "100,00", 10000L, "INTI *TOMORROWLAND", 3, 3),
            new BradescoEntry(MonthDay.of(12, 7), "145,00", 14500L, "HOTEL EXT", null, null)
        ), result);

        List<Transaction> transactions = reader.read(pdf);
        assertEquals(5, transactions.size());
        assertEquals(new Transaction(MonthDay.of(12, 5), "642,80"), transactions.get(2));
    }

    @Test
    void readDetailedShouldFailWhenParsedSumDiffersFromTotalFaturaEmReal() throws IOException {
        Path pdf = tempDir.resolve("bradesco-mismatch.pdf");
        try (var doc = new PDDocument()) {
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (var cs = new PDPageContentStream(doc, page)) {
                drawText(cs, 40, 750, "Data");
                drawText(cs, 80, 750, "Historico de Lancamentos");
                drawText(cs, 210, 750, "Cidade");
                drawText(cs, 270, 750, "US$");
                drawText(cs, 335, 750, "R$");

                drawText(cs, 40, 730, "05/12");
                drawText(cs, 80, 730, "PADARIA");
                drawText(cs, 210, 730, "SAO PAULO");
                drawText(cs, 332, 730, "50,00");

                drawText(cs, 40, 710, "Total da fatura em real");
                drawText(cs, 332, 710, "80,00");
            }
            doc.save(pdf.toFile());
        }

        var ex = assertThrows(IllegalStateException.class, () -> reader.readDetailed(pdf));
        assertTrue(ex.getMessage().contains("50,00"));
        assertTrue(ex.getMessage().contains("80,00"));
    }

    @Test
    void readDetailedShouldFailWhenLancamentosHeaderIsMissing() throws IOException {
        Path pdf = tempDir.resolve("bradesco-no-header.pdf");
        try (var doc = new PDDocument()) {
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (var cs = new PDPageContentStream(doc, page)) {
                drawText(cs, 40, 750, "Documento sem tabela de lancamentos");
            }
            doc.save(pdf.toFile());
        }

        var ex = assertThrows(IllegalStateException.class, () -> reader.readDetailed(pdf));
        assertTrue(ex.getMessage().contains("Lançamentos"));
    }

    @Test
    void readDetailedShouldFailWhenTotalFaturaEmRealIsMissing() throws IOException {
        Path pdf = tempDir.resolve("bradesco-no-total.pdf");
        try (var doc = new PDDocument()) {
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (var cs = new PDPageContentStream(doc, page)) {
                drawText(cs, 40, 750, "Data");
                drawText(cs, 80, 750, "Historico de Lancamentos");
                drawText(cs, 210, 750, "Cidade");
                drawText(cs, 270, 750, "US$");
                drawText(cs, 335, 750, "R$");

                drawText(cs, 40, 730, "05/12");
                drawText(cs, 80, 730, "PADARIA");
                drawText(cs, 210, 730, "SAO PAULO");
                drawText(cs, 332, 730, "50,00");
            }
            doc.save(pdf.toFile());
        }

        var ex = assertThrows(IllegalStateException.class, () -> reader.readDetailed(pdf));
        assertTrue(ex.getMessage().contains("Total da fatura em real"));
    }

    private void drawText(PDPageContentStream cs, float x, float y, String text) throws IOException {
        cs.beginText();
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 8);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }
}
