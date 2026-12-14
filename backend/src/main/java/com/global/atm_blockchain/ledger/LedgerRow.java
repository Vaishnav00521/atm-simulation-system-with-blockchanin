package com.global.atm_blockchain.ledger;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;

/**
 * One side of a movement with everything its hash covers, including the facts of the
 * transaction it belongs to, so that editing either table shows.
 *
 * @param balanceAfter null on the bank's side, which has no running balance
 */
public record LedgerRow(
        long seq,
        long transactionId,
        String reference,
        String type,
        Long payerId,
        Long payeeId,
        long accountId,
        String currency,
        BigDecimal amount,
        BigDecimal balanceAfter,
        Instant createdAt,
        String prevHash) {

    /** The hash the first row builds on. */
    public static final String START = "0".repeat(64);

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSS'Z'").withZone(ZoneOffset.UTC);

    /*
     * The fixed form: these fields in this order, one per line. Changing it breaks every
     * stored hash, so a new form needs a new version number. No field can contain a line break.
     */
    String canonical() {
        return String.join("\n",
                "v1",
                Long.toString(seq),
                Long.toString(transactionId),
                reference,
                type,
                payerId == null ? "-" : payerId.toString(),
                payeeId == null ? "-" : payeeId.toString(),
                Long.toString(accountId),
                currency,
                amount.setScale(2).toPlainString(),
                balanceAfter == null ? "-" : balanceAfter.setScale(2).toPlainString(),
                TIME.format(createdAt),
                prevHash);
    }

    public String hash() {
        return sha256(canonical());
    }

    public static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
