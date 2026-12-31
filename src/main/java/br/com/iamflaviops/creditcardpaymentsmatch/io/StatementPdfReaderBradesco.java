package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;
import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;
import br.com.iamflaviops.creditcardpaymentsmatch.organizze.OrganizzeStatementMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class StatementPdfReaderBradesco implements BradescoStatementReader {

    private static final float LINE_Y_TOLERANCE = 2.5f;
    private static final float WORD_GAP_THRESHOLD = 1.5f;
    private static final float COLUMN_MARGIN = 2.0f;
    private static final float RIGHT_BOUNDARY_MARGIN = 15.0f;

    private static final Pattern DATE_PREFIX = Pattern.compile("^(\\d{2})/(\\d{2})(?:\\s|$)");
    private static final Pattern BRL_AMOUNT = Pattern.compile("^([\\d.]+,\\d{2})(-?)$");
    private static final Pattern BRL_AMOUNT_IN_LINE = Pattern.compile("([\\d.]+,\\d{2})\\s*(-?)$");
    private static final Pattern INSTALLMENT = Pattern.compile("(?<!\\d)(\\d{2})/(\\d{2})(?!\\d)");
    private static final Pattern CARD_HEADER = Pattern.compile(".*cart[aã]o\\s+\\d{4}\\s+xxxx\\s+xxxx\\s+\\d{4}.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOTAL_FATURA_REAL = Pattern.compile("total\\s+da\\s+fatura\\s+em\\s+real\\s+([\\d.]+,\\d{2})", Pattern.CASE_INSENSITIVE);

    @Override
    public List<Transaction> read(Path path) {
        return readDetailed(path).stream()
            .map(BradescoEntry::toTransaction)
            .toList();
    }

    @Override
    public List<BradescoEntry> readDetailed(Path path) {
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            var pages = extractPages(document);
            return parsePages(pages);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read Bradesco PDF statement: " + path, e);
        }
    }

    List<BradescoEntry> parsePages(List<List<PdfLine>> pages) {
        var entries = new ArrayList<BradescoEntry>();
        boolean foundLancamentosHeader = false;
        boolean inLancamentos = false;
        ColumnBounds bounds = null;
        PendingRow pending = null;
        Long expectedTotalCents = null;

        for (var pageLines : pages) {
            for (var line : pageLines) {
                var fullText = line.fullText();
                var normalizedFull = normalize(fullText);

                if (!foundLancamentosHeader) {
                    var detected = detectColumnBounds(line);
                    if (detected != null) {
                        bounds = detected;
                        foundLancamentosHeader = true;
                        inLancamentos = true;
                    }
                    continue;
                }

                if (!inLancamentos) {
                    continue;
                }

                if (isPageHeaderLine(normalizedFull)) {
                    continue;
                }

                if (isPageFooterStart(normalizedFull)) {
                    pending = flushPending(pending, entries);
                    break;
                }

                var clipped = line.clipRight(bounds.rightBoundaryX());
                if (clipped.tokens().isEmpty()) {
                    continue;
                }

                var clippedText = clipped.fullText();
                var normalizedClipped = normalize(clippedText);

                if (normalizedClipped.startsWith("total da fatura em real")) {
                    pending = flushPending(pending, entries);
                    expectedTotalCents = extractTotalFaturaCents(clippedText);
                    inLancamentos = false;
                    break;
                }

                if (normalizedClipped.startsWith("total para ") || CARD_HEADER.matcher(clippedText).matches()) {
                    pending = flushPending(pending, entries);
                    continue;
                }

                if (isRepeatedTableHeader(normalizedClipped)) {
                    continue;
                }

                var firstToken = clipped.tokens().get(0);
                var dateMatcher = DATE_PREFIX.matcher(firstToken.text());
                boolean isNewRow = firstToken.x() < bounds.descStartX() - COLUMN_MARGIN && dateMatcher.find();

                if (isNewRow) {
                    pending = flushPending(pending, entries);
                    int day = Integer.parseInt(dateMatcher.group(1));
                    int month = Integer.parseInt(dateMatcher.group(2));
                    pending = new PendingRow(MonthDay.of(month, day));
                    appendRowSegments(pending, clipped, bounds, true);
                } else if (pending != null) {
                    appendRowSegments(pending, clipped, bounds, false);
                }
            }
            pending = flushPending(pending, entries);
        }

        if (!foundLancamentosHeader) {
            throw new IllegalStateException("Could not find 'Lançamentos' table header in Bradesco PDF statement.");
        }

        if (expectedTotalCents == null) {
            throw new IllegalStateException("Could not find 'Total da fatura em real' in Bradesco PDF statement.");
        }

        long actualTotalCents = entries.stream().mapToLong(BradescoEntry::amountCents).sum();
        if (actualTotalCents != expectedTotalCents) {
            long diffCents = actualTotalCents - expectedTotalCents;
            throw new IllegalStateException(
                "Bradesco PDF total mismatch: parsed R$ " + OrganizzeStatementMapper.formatCents(actualTotalCents)
                    + " but 'Total da fatura em real' is R$ " + OrganizzeStatementMapper.formatCents(expectedTotalCents)
                    + " (difference: R$ " + OrganizzeStatementMapper.formatCents(diffCents) + ")."
            );
        }

        return entries;
    }

    private void appendRowSegments(PendingRow pending, PdfLine line, ColumnBounds bounds, boolean skipDateToken) {
        var tokens = line.tokens();
        int startIdx = 0;
        if (skipDateToken) {
            var first = tokens.get(0);
            var afterDate = DATE_PREFIX.matcher(first.text()).replaceFirst("").trim();
            if (!afterDate.isEmpty()) {
                pending.appendDescription(afterDate);
            }
            startIdx = 1;
        }

        for (int i = startIdx; i < tokens.size(); i++) {
            var token = tokens.get(i);
            var text = token.text().trim();
            if (text.isEmpty()) {
                continue;
            }

            if (token.x() >= bounds.amountSearchStartX()) {
                if ("-".equals(text)) {
                    if (pending.hasAmount()) {
                        pending.credit = true;
                    }
                    continue;
                }
                var amountMatcher = BRL_AMOUNT.matcher(text);
                if (amountMatcher.matches()) {
                    pending.amount = amountMatcher.group(1);
                    if ("-".equals(amountMatcher.group(2))) {
                        pending.credit = true;
                    }
                    continue;
                }
            }

            if (token.x() < bounds.cityStartX() - COLUMN_MARGIN) {
                pending.appendDescription(text);
            }
            // City, US$, and Cotação do Dólar tokens are intentionally ignored.
        }
    }

    private PendingRow flushPending(PendingRow pending, List<BradescoEntry> entries) {
        if (pending == null || pending.credit || !pending.hasAmount()) {
            return null;
        }

        var parsedDescription = parseDescriptionAndInstallment(pending.description.toString());
        var description = parsedDescription.cleanDescription().isBlank()
            ? "Compra Bradesco"
            : parsedDescription.cleanDescription();

        entries.add(new BradescoEntry(
            pending.date,
            pending.amount,
            StatementFileReaderBradesco.parseAmountCents(pending.amount),
            description,
            parsedDescription.installment(),
            parsedDescription.totalInstallments()
        ));
        return null;
    }

    private ParsedDescription parseDescriptionAndInstallment(String rawDescription) {
        var normalized = rawDescription.replaceAll("\\s+", " ").trim();
        Matcher matcher = INSTALLMENT.matcher(normalized);
        Integer installment = null;
        Integer totalInstallments = null;
        int matchStart = -1;
        int matchEnd = -1;

        while (matcher.find()) {
            int current = Integer.parseInt(matcher.group(1));
            int total = Integer.parseInt(matcher.group(2));
            if (current >= 1 && total >= 2 && current <= total) {
                installment = current;
                totalInstallments = total;
                matchStart = matcher.start();
                matchEnd = matcher.end();
            }
        }

        if (installment == null) {
            return new ParsedDescription(normalized, null, null);
        }

        var cleaned = (normalized.substring(0, matchStart) + " " + normalized.substring(matchEnd))
            .replaceAll("\\s+", " ")
            .trim();
        return new ParsedDescription(cleaned, installment, totalInstallments);
    }

    private ColumnBounds detectColumnBounds(PdfLine line) {
        PdfToken dataToken = null;
        PdfToken historicoToken = null;
        PdfToken cidadeToken = null;
        PdfToken usdToken = null;
        PdfToken amountToken = null;

        for (var token : line.tokens()) {
            var norm = normalize(token.text());
            if (dataToken == null && norm.equals("data")) {
                dataToken = token;
            } else if (historicoToken == null && norm.startsWith("historico")) {
                historicoToken = token;
            } else if (cidadeToken == null && norm.startsWith("cidade")) {
                cidadeToken = token;
            } else if (usdToken == null && norm.equals("us$")) {
                usdToken = token;
            } else if (amountToken == null && norm.equals("r$")) {
                amountToken = token;
            }
        }

        if (dataToken == null || historicoToken == null || cidadeToken == null || amountToken == null) {
            return null;
        }

        float amountSearchStartX = usdToken != null
            ? Math.max(cidadeToken.endX(), amountToken.x() - 35f)
            : amountToken.x() - 35f;
        float rightBoundaryX = amountToken.endX() + RIGHT_BOUNDARY_MARGIN;

        return new ColumnBounds(
            historicoToken.x(),
            cidadeToken.x(),
            amountSearchStartX,
            rightBoundaryX
        );
    }

    private boolean isRepeatedTableHeader(String normalizedText) {
        return normalizedText.startsWith("data ") && normalizedText.contains("historico") && normalizedText.contains("r$");
    }

    private boolean isPageHeaderLine(String normalizedText) {
        return normalizedText.startsWith("pagina ")
            || normalizedText.startsWith("fatura mensal");
    }

    private boolean isPageFooterStart(String normalizedText) {
        return normalizedText.startsWith("mensagem importante")
            || normalizedText.startsWith("central de atendimento")
            || normalizedText.startsWith("sac bradesco")
            || normalizedText.startsWith("baixe o app bradesco");
    }

    private Long extractTotalFaturaCents(String lineText) {
        var matcher = TOTAL_FATURA_REAL.matcher(lineText);
        if (matcher.find()) {
            return StatementFileReaderBradesco.parseAmountCents(matcher.group(1));
        }
        var fallback = BRL_AMOUNT_IN_LINE.matcher(lineText);
        if (fallback.find()) {
            return StatementFileReaderBradesco.parseAmountCents(fallback.group(1));
        }
        return null;
    }

    private static String normalize(String text) {
        var stripped = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "");
        return stripped.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private List<List<PdfLine>> extractPages(PDDocument document) throws IOException {
        var pages = new ArrayList<List<PdfLine>>();
        for (int pageNum = 1; pageNum <= document.getNumberOfPages(); pageNum++) {
            var collector = new PositionedTextCollector();
            collector.setStartPage(pageNum);
            collector.setEndPage(pageNum);
            collector.setSortByPosition(true);
            collector.getText(document);
            pages.add(collector.buildLines());
        }
        return pages;
    }

    record PdfToken(float x, float y, float endX, String text) {
    }

    record PdfLine(float y, List<PdfToken> tokens) {
        String fullText() {
            var sb = new StringBuilder();
            for (var token : tokens) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(token.text());
            }
            return sb.toString().trim();
        }

        PdfLine clipRight(float maxEndX) {
            var kept = tokens.stream()
                .filter(t -> t.x() <= maxEndX)
                .toList();
            return new PdfLine(y, kept);
        }
    }

    private record ColumnBounds(
        float descStartX,
        float cityStartX,
        float amountSearchStartX,
        float rightBoundaryX
    ) {
    }

    private record ParsedDescription(String cleanDescription, Integer installment, Integer totalInstallments) {
    }

    private static final class PendingRow {
        final MonthDay date;
        final StringBuilder description = new StringBuilder();
        String amount;
        boolean credit;

        PendingRow(MonthDay date) {
            this.date = date;
        }

        void appendDescription(String text) {
            if (!description.isEmpty()) {
                description.append(' ');
            }
            description.append(text);
        }

        boolean hasAmount() {
            return amount != null && !amount.isBlank();
        }
    }

    private static final class PositionedTextCollector extends PDFTextStripper {
        private final List<PdfToken> rawTokens = new ArrayList<>();

        PositionedTextCollector() {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) {
            if (textPositions == null || textPositions.isEmpty()) {
                return;
            }
            var currentText = new StringBuilder();
            float tokenStartX = -1;
            float tokenEndX = -1;
            float tokenY = -1;

            for (var pos : textPositions) {
                var unicode = pos.getUnicode();
                if (unicode == null || unicode.isEmpty()) {
                    continue;
                }
                if (unicode.isBlank()) {
                    flushToken(currentText, tokenStartX, tokenY, tokenEndX);
                    tokenStartX = -1;
                    continue;
                }

                float x = pos.getXDirAdj();
                float y = pos.getYDirAdj();
                float endX = x + pos.getWidthDirAdj();

                if (tokenStartX >= 0 && (Math.abs(y - tokenY) > LINE_Y_TOLERANCE || x - tokenEndX > WORD_GAP_THRESHOLD)) {
                    flushToken(currentText, tokenStartX, tokenY, tokenEndX);
                    tokenStartX = -1;
                }

                if (tokenStartX < 0) {
                    tokenStartX = x;
                    tokenY = y;
                    tokenEndX = endX;
                } else {
                    tokenEndX = Math.max(tokenEndX, endX);
                }
                currentText.append(unicode);
            }
            flushToken(currentText, tokenStartX, tokenY, tokenEndX);
        }

        private void flushToken(StringBuilder text, float startX, float y, float endX) {
            if (text.isEmpty() || startX < 0) {
                text.setLength(0);
                return;
            }
            rawTokens.add(new PdfToken(startX, y, endX, text.toString()));
            text.setLength(0);
        }

        List<PdfLine> buildLines() {
            if (rawTokens.isEmpty()) {
                return List.of();
            }
            var sorted = new ArrayList<>(rawTokens);
            sorted.sort(Comparator.comparingDouble(PdfToken::y).thenComparingDouble(PdfToken::x));

            var lines = new ArrayList<PdfLine>();
            var currentLineTokens = new ArrayList<PdfToken>();
            float currentY = sorted.get(0).y();

            for (var token : sorted) {
                if (Math.abs(token.y() - currentY) > LINE_Y_TOLERANCE) {
                    currentLineTokens.sort(Comparator.comparingDouble(PdfToken::x));
                    lines.add(new PdfLine(currentY, List.copyOf(currentLineTokens)));
                    currentLineTokens.clear();
                    currentY = token.y();
                }
                currentLineTokens.add(token);
            }
            if (!currentLineTokens.isEmpty()) {
                currentLineTokens.sort(Comparator.comparingDouble(PdfToken::x));
                lines.add(new PdfLine(currentY, List.copyOf(currentLineTokens)));
            }
            return lines;
        }
    }
}
