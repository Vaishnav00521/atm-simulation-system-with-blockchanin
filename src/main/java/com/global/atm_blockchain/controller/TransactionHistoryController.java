package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.dto.PageResponse;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.payment.TransactionView;
import com.global.atm_blockchain.repository.TransactionRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@RestController
@RequestMapping("/api/transactions")
public class TransactionHistoryController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "timestamp", "id");

    private final TransactionRepository transactions;

    public TransactionHistoryController(TransactionRepository transactions) {
        this.transactions = transactions;
    }

    /** The logged-in user's transactions, newest first. */
    @GetMapping
    public PageResponse<TransactionView> history(Principal principal,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 @RequestParam(required = false) CurrencyCode currency,
                                                 @RequestParam(required = false) PaymentType type) {
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), NEWEST_FIRST);
        return PageResponse.of(transactions.search(principal.getName(),
                        currency == null ? null : currency.name(),
                        type == null ? null : type.name(),
                        request)
                .map(tx -> TransactionView.of(tx, null)));
    }
}
