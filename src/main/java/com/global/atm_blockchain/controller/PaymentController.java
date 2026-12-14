package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.account.Money;
import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.dto.PaymentRequest;
import com.global.atm_blockchain.dto.TransferRequest;
import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.payment.PaymentCommand;
import com.global.atm_blockchain.payment.PaymentResult;
import com.global.atm_blockchain.payment.PaymentService;
import com.global.atm_blockchain.payment.PaymentType;
import com.global.atm_blockchain.payment.TransactionView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.regex.Pattern;

/**
 * Moving money. Every request needs an Idempotency-Key header (a new random value per
 * intended payment): sending the same request again returns the first result. Withdrawals and
 * transfers also need an approval, in the X-Approval header; see ApprovalController.
 */
@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    public static final String KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9._:-]{1,100}");

    private final PaymentService payments;
    private final ClientIpResolver clientIpResolver;
    private final Money money;

    public PaymentController(PaymentService payments, ClientIpResolver clientIpResolver, Money money) {
        this.payments = payments;
        this.money = money;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/deposit")
    public ResponseEntity<TransactionView> deposit(Principal principal, HttpServletRequest http,
                                                   @RequestHeader(value = KEY_HEADER, required = false) String key,
                                                   @Valid @RequestBody PaymentRequest request) {
        return pay(principal, http, key, null, PaymentType.DEPOSIT, request.currency(), request.amount(), null);
    }

    @PostMapping("/withdraw")
    public ResponseEntity<TransactionView> withdraw(Principal principal, HttpServletRequest http,
                                                    @RequestHeader(value = KEY_HEADER, required = false) String key,
                                                    @RequestHeader(value = ApprovalController.HEADER, required = false)
                                                    String approval,
                                                    @Valid @RequestBody PaymentRequest request) {
        return pay(principal, http, key, approval, PaymentType.WITHDRAW, request.currency(), request.amount(), null);
    }

    /** Moves money to another user of this application. */
    @PostMapping("/transfer")
    public ResponseEntity<TransactionView> transfer(Principal principal, HttpServletRequest http,
                                                    @RequestHeader(value = KEY_HEADER, required = false) String key,
                                                    @RequestHeader(value = ApprovalController.HEADER, required = false)
                                                    String approval,
                                                    @Valid @RequestBody TransferRequest request) {
        return pay(principal, http, key, approval, PaymentType.TRANSFER, request.currency(), request.amount(),
                request.recipient());
    }

    static void requireKey(String key) {
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, KEY_HEADER
                    + " header is required: 1 to 100 letters, digits, '.', '_', ':' or '-'");
        }
    }

    private ResponseEntity<TransactionView> pay(Principal principal, HttpServletRequest http, String key,
                                                String approval, PaymentType type, String currency, BigDecimal amount,
                                                String recipient) {
        requireKey(key);
        money.requireCurrency(currency);
        PaymentResult result = payments.execute(new PaymentCommand(principal.getName(), type,
                amount, recipient, key, clientIpResolver.resolve(http), approval, false));
        return ResponseEntity.ok()
                .header(REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(result.transaction());
    }
}
