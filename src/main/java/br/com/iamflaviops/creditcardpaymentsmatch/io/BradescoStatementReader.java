package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.BradescoEntry;

import java.nio.file.Path;
import java.util.List;

public interface BradescoStatementReader extends StatementFileReader {

    List<BradescoEntry> readDetailed(Path path);
}
