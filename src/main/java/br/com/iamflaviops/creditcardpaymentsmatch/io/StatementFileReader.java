package br.com.iamflaviops.creditcardpaymentsmatch.io;

import br.com.iamflaviops.creditcardpaymentsmatch.model.Transaction;

import java.nio.file.Path;
import java.util.List;

public interface StatementFileReader {

    List<Transaction> read(Path path);
}
