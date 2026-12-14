package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.export.StatementCsv;
import java.nio.charset.StandardCharsets;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.TransactionView;
import com.global.atm_blockchain.repository.TransactionRepository;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditLogService;
import com.global.atm_blockchain.service.PdfReceiptService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.security.Principal;
import java.util.List;

/**
 * ExportController — Handles exporting transaction data to CSV or PDF formats.
 */
@RestController
@RequestMapping("/api/export")
public class ExportController {

    private final TransactionRepository transactionRepository;
    private final PdfReceiptService pdfReceiptService;
    private final AuditLogService auditLogService;
    private final StatementCsv statementCsv;
    private final UserRepository users;

    public ExportController(TransactionRepository transactionRepository, PdfReceiptService pdfReceiptService,
                            AuditLogService auditLogService, StatementCsv statementCsv, UserRepository users) {
        this.users = users;
        this.transactionRepository = transactionRepository;
        this.pdfReceiptService = pdfReceiptService;
        this.auditLogService = auditLogService;
        this.statementCsv = statementCsv;
    }

    /** Export all user transactions as CSV (Tax Export) */
    @GetMapping("/transactions/csv")
    public ResponseEntity<String> exportTransactionsCsv(Principal principal) {
        String username = principal.getName();
        List<TransactionView> transactions = all(username);

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"tax_export.csv\"");
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));

        auditLogService.logSuccess(username, "TAX_EXPORT", "Exported " + transactions.size() + " records to CSV", "system");

        return ResponseEntity.ok().headers(headers).body(statementCsv.write(transactions));
    }

    /** Download a PDF receipt for a specific transaction */
    @GetMapping("/receipt/pdf/{id}")
    public ResponseEntity<byte[]> downloadPdfReceipt(Principal principal, @PathVariable Long id) throws IOException {
        String username = principal.getName();
        // Someone else's transaction looks the same as a missing one
        Long userId = userId(username);
        TransactionView transaction = transactionRepository.findByIdFor(id, userId)
                .map(tx -> TransactionView.of(tx, userId, null))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Transaction not found"));

        byte[] pdfBytes = pdfReceiptService.generateReceipt(transaction);
        auditLogService.logSuccess(username, "RECEIPT_DOWNLOAD", "Downloaded PDF receipt for TX " + id, "system");
        return pdf(pdfBytes, "receipt_" + id + ".pdf");
    }

    /** Download a PDF statement for all transactions */
    @GetMapping("/statement/pdf")
    public ResponseEntity<byte[]> downloadPdfStatement(Principal principal) throws IOException {
        String username = principal.getName();
        List<TransactionView> transactions = all(username);

        byte[] pdfBytes = pdfReceiptService.generateStatement(transactions);
        auditLogService.logSuccess(username, "STATEMENT_DOWNLOAD", "Downloaded PDF statement", "system");
        return pdf(pdfBytes, "statement.pdf");
    }

    private Long userId(String username) {
        return users.findByUsername(username).map(User::getId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }

    /** Both directions, newest first. */
    private List<TransactionView> all(String username) {
        Long userId = userId(username);
        return transactionRepository.findAllFor(userId).stream()
                .map(tx -> TransactionView.of(tx, userId, null))
                .toList();
    }

    private static ResponseEntity<byte[]> pdf(byte[] bytes, String filename) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDispositionFormData("attachment", filename);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }
}
