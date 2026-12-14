package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.dto.PageResponse;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.payment.TransactionView;
import com.global.atm_blockchain.repository.AuditEventRepository;
import com.global.atm_blockchain.repository.TransactionRepository;
import com.global.atm_blockchain.repository.UserRepository;
import com.global.atm_blockchain.security.AuditEvent;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

@RestController
@RequestMapping("/api/transactions")
public class TransactionHistoryController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private static final List<String> REFUSED_PAYMENTS =
            List.of("DEPOSIT_FAILED", "WITHDRAW_FAILED", "TRANSFER_FAILED");

    /** A payment the bank refused. It moved nothing, so it is in the audit log and not the ledger. */
    public record FailedPayment(Long id, String type, String status, String request, String reason,
                                Instant timestamp) {}

    private final TransactionRepository transactions;
    private final UserRepository users;
    private final AuditEventRepository events;

    public TransactionHistoryController(TransactionRepository transactions, UserRepository users,
                                        AuditEventRepository events) {
        this.transactions = transactions;
        this.users = users;
        this.events = events;
    }

    /** The logged-in user's refused payments, newest first. */
    @GetMapping("/failed")
    public PageResponse<FailedPayment> failed(Principal principal,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "timestamp", "id"));
        return PageResponse.of(events.findByUsernameAndActionIn(principal.getName(), REFUSED_PAYMENTS, request)
                .map(TransactionHistoryController::failedPayment));
    }

    private static FailedPayment failedPayment(AuditEvent event) {
        // Written by PaymentService as "what was asked | why it was refused"
        String detail = event.getDetail() == null ? "" : event.getDetail();
        int split = detail.lastIndexOf(" | ");
        return new FailedPayment(event.getId(), event.getAction().replace("_FAILED", ""), "FAILED",
                split < 0 ? detail : detail.substring(0, split),
                split < 0 ? null : detail.substring(split + 3),
                event.getTimestamp().atZone(ZoneId.systemDefault()).toInstant());
    }

    /** The logged-in user's transactions, newest first. */
    @GetMapping
    public PageResponse<TransactionView> history(Principal principal,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 @RequestParam(required = false) PaymentType type) {
        User user = users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), NEWEST_FIRST);
        return PageResponse.of(transactions.search(user.getId(), type == null ? null : type.name(), request)
                .map(tx -> TransactionView.of(tx, user.getId(), null)));
    }
}
