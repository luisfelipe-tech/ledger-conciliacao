package com.luisfelipe.ledger.application;

import java.util.List;

public interface StatementParser {

    List<ParsedStatementRow> parse(byte[] csvBytes);
}
