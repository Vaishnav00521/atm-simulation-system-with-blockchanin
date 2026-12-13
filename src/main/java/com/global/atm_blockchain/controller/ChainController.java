package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.chain.ChainTransfer;
import com.global.atm_blockchain.chain.ChainTransferRepository;
import com.global.atm_blockchain.chain.WalletService;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.config.properties.ChainProperties;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.payment.PaymentCommand;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.payment.TransactionView;
import com.global.atm_blockchain.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The user's wallet and the withdrawals sent to it. */
@RestController
@RequestMapping("/api")
public class ChainController {

    public record LinkRequest(String challengeId, String address, String signature, String password) {}

    public record WithdrawalRequest(BigDecimal amount) {}

    public record Withdrawal(Long transactionId, BigDecimal amount, String to, ChainTransfer.Status status,
                             String txHash, String explorerUrl, LocalDateTime createdAt, LocalDateTime completedAt) {}

    private final WalletService wallets;
    private final PaymentService payments;
    private final ChainTransferRepository transfers;
    private final UserRepository users;
    private final ChainProperties chain;
    private final ClientIpResolver clientIpResolver;

    public ChainController(WalletService wallets, PaymentService payments, ChainTransferRepository transfers,
                           UserRepository users, ChainProperties chain, ClientIpResolver clientIpResolver) {
        this.wallets = wallets;
        this.payments = payments;
        this.transfers = transfers;
        this.users = users;
        this.chain = chain;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/wallet")
    public Map<String, String> wallet(Principal principal) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("address", currentUser(principal).getWalletAddress());
        return body;
    }

    @PostMapping("/wallet/challenge")
    public WalletService.Challenge challenge(Principal principal) {
        return wallets.challenge(currentUser(principal));
    }

    @PostMapping("/wallet/link")
    public Map<String, String> link(Principal principal, @RequestBody LinkRequest body, HttpServletRequest request) {
        return Map.of("address", wallets.link(currentUser(principal), body.challengeId(), body.address(),
                body.signature(), body.password(), clientIpResolver.resolve(request)));
    }

    @PostMapping("/wallet/unlink")
    public Map<String, Boolean> unlink(Principal principal, @RequestBody LinkRequest body, HttpServletRequest request) {
        wallets.unlink(currentUser(principal), body.password(), clientIpResolver.resolve(request));
        return Map.of("success", true);
    }

    /** Sends ether from the ledger balance to the linked wallet; there is no other destination. */
    @PostMapping("/chain/withdrawals")
    public ResponseEntity<TransactionView> withdraw(
            Principal principal, HttpServletRequest request,
            @RequestHeader(value = PaymentController.KEY_HEADER, required = false) String key,
            @RequestBody WithdrawalRequest body) {
        PaymentController.requireKey(key);
        if (!chain.enabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "On-chain withdrawals are currently disabled.");
        }
        User user = currentUser(principal);
        if (user.getWalletAddress() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "Link your wallet first.");
        }
        if (body.amount() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "amount: is required");
        }
        if (body.amount().compareTo(chain.maxWithdrawal()) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "At most "
                    + chain.maxWithdrawal().toPlainString() + " ETH can be sent on-chain at a time.");
        }
        PaymentResult result = payments.withdrawOnchain(new PaymentCommand(user.getUsername(),
                PaymentType.CHAIN_WITHDRAW, CurrencyCode.ETH, body.amount(), user.getWalletAddress(), key,
                clientIpResolver.resolve(request)));
        return ResponseEntity.ok()
                .header(PaymentController.REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.transaction());
    }

    @GetMapping("/chain/withdrawals")
    public List<Withdrawal> withdrawals(Principal principal) {
        return transfers.findTop50ByUserIdOrderByIdDesc(currentUser(principal).getId()).stream()
                .map(t -> new Withdrawal(t.getTransactionId(), CurrencyCode.format(t.getAmount()), t.getToAddress(),
                        t.getStatus(), t.getTxHash(), explorerUrl(t), t.getCreatedAt(), t.getCompletedAt()))
                .toList();
    }

    private String explorerUrl(ChainTransfer transfer) {
        return chain.explorerUrl().isBlank() || transfer.getTxHash() == null
                ? null
                : chain.explorerUrl().replaceAll("/+$", "") + "/tx/" + transfer.getTxHash();
    }

    private User currentUser(Principal principal) {
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
