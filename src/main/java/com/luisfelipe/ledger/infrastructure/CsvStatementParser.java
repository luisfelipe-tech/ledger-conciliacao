package com.luisfelipe.ledger.infrastructure;

import com.luisfelipe.ledger.application.ParsedStatementRow;
import com.luisfelipe.ledger.application.StatementParser;
import com.luisfelipe.ledger.domain.DomainException;
import com.luisfelipe.ledger.domain.InvalidAmountException;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class CsvStatementParser implements StatementParser {

    private static final String EXPECTED_HEADER = "external_id,end_to_end_id,txid,amount,occurred_at";

    @Override
    public List<ParsedStatementRow> parse(byte[] csvBytes) {
        List<ParsedStatementRow> rows = new ArrayList<>();
        try (BufferedReader reader =
                new BufferedReader(new InputStreamReader(new ByteArrayInputStream(csvBytes), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            if (header == null || !header.trim().equals(EXPECTED_HEADER)) {
                throw new DomainException("Invalid CSV header. Expected: " + EXPECTED_HEADER);
            }
            String line;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue;
                }
                rows.add(parseLine(line, lineNumber));
            }
            return rows;
        } catch (IOException ex) {
            throw new DomainException("Failed to read CSV statement");
        }
    }

    private ParsedStatementRow parseLine(String line, int lineNumber) {
        String[] parts = line.split(",", -1);
        if (parts.length != 5) {
            throw new DomainException("Invalid CSV column count at line " + lineNumber);
        }
        String externalId = parts[0].trim();
        String endToEndId = parts[1].trim();
        String txid = parts[2].trim();
        String amountStr = parts[3].trim();
        String occurredAtStr = parts[4].trim();

        if (externalId.isBlank() || externalId.length() > 100) {
            throw new DomainException("Invalid external_id at line " + lineNumber);
        }
        BigDecimal amount = parseAmount(amountStr, lineNumber);
        Instant occurredAt = parseOccurredAt(occurredAtStr, lineNumber);

        return new ParsedStatementRow(
                externalId, endToEndId.isBlank() ? null : endToEndId, txid.isBlank() ? null : txid, amount, occurredAt);
    }

    private BigDecimal parseAmount(String raw, int lineNumber) {
        BigDecimal value;
        try {
            value = new BigDecimal(raw);
        } catch (NumberFormatException ex) {
            throw new InvalidAmountException("Invalid amount at line " + lineNumber);
        }
        if (value.scale() > 2) {
            throw new InvalidAmountException("Amount must have at most 2 decimal places at line " + lineNumber);
        }
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            throw new InvalidAmountException("Amount must not be zero at line " + lineNumber);
        }
        return value.setScale(2);
    }

    private Instant parseOccurredAt(String raw, int lineNumber) {
        try {
            return OffsetDateTime.parse(raw).toInstant();
        } catch (DateTimeParseException ex) {
            throw new DomainException("Invalid occurred_at (must include timezone offset) at line " + lineNumber);
        }
    }
}
