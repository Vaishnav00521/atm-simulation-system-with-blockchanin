package com.global.atm_blockchain.export;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.Transaction;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Transactions as CSV (RFC 4180). */
@Component
public class StatementCsv {

    private static final String HEADER =
            "ID,Reference,Date,Type,Direction,Currency,Amount,Fee,Status,Counterparty,Blockchain_Hash";

    public String write(List<Transaction> transactions) {
        StringBuilder csv = new StringBuilder(HEADER).append("\r\n");
        for (Transaction tx : transactions) {
            csv.append(Stream.of(tx.getId(), tx.getReferenceId(), tx.getTimestamp(), tx.getType(),
                            tx.getDirection(), tx.getCurrency(), number(tx.getAmount()), number(tx.getFee()),
                            tx.getStatus(), tx.getCounterparty(), tx.getTxHash())
                    .map(StatementCsv::cell)
                    .collect(Collectors.joining(",")));
            csv.append("\r\n");
        }
        return csv.toString();
    }

    private static String number(java.math.BigDecimal value) {
        return value == null ? null : CurrencyCode.format(value).toPlainString();
    }

    static String cell(Object value) {
        if (value == null) {
            return "";
        }
        String text = value.toString();
        // Spreadsheets run text starting with these as a formula, and a username can be anything
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            text = "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
