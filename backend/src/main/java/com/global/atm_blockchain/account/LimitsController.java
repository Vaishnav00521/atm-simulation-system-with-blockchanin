package com.global.atm_blockchain.account;

import com.global.atm_blockchain.auth.ApprovalController;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.ControlsProperties;
import com.global.atm_blockchain.config.properties.LedgerProperties;
import com.global.atm_blockchain.payment.VelocityPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Instant;

/**
 * How much of the signed-in user's withdrawal limits is used, and the lower limits they chose.
 * dailyLimit and weeklyLimit are what applies: the lower of the bank's and the user's own.
 */
@RestController
@RequestMapping("/api/limits")
public class LimitsController {

    public record Limits(String currency, BigDecimal dailyUsed, BigDecimal dailyLimit,
                         BigDecimal weeklyUsed, BigDecimal weeklyLimit,
                         BigDecimal bankDaily, BigDecimal bankWeekly,
                         BigDecimal ownDaily, BigDecimal ownWeekly,
                         BigDecimal pendingDaily, BigDecimal pendingWeekly, Instant pendingAt) {}

    private final VelocityPolicy velocity;
    private final AccountControls controls;
    private final UserRepository users;
    private final Money money;
    private final LedgerProperties bank;
    private final ControlsProperties switches;

    public LimitsController(VelocityPolicy velocity, AccountControls controls, UserRepository users, Money money,
                            LedgerProperties bank, ControlsProperties switches) {
        this.switches = switches;
        this.velocity = velocity;
        this.controls = controls;
        this.users = users;
        this.money = money;
        this.bank = bank;
    }

    @GetMapping
    public Limits limits(Principal principal) {
        return limitsOf(currentUser(principal));
    }

    /** Lower a limit at once; raise one with an approval, to take effect after a day. */
    @PutMapping("/own")
    public Limits setOwn(Principal principal, @RequestBody AccountControls.LimitRequest body,
                         @RequestHeader(value = ApprovalController.HEADER, required = false) String approval) {
        ControlsProperties.requireOn(switches.ownLimits());
        User user = currentUser(principal);
        controls.setLimits(user, body, approval);
        return limitsOf(user);
    }

    private Limits limitsOf(User user) {
        VelocityPolicy.Usage usage = velocity.usage(user.getId());
        AccountControls.Controls own = controls.of(user.getId());
        Instant now = Instant.now();
        boolean waiting = controls.raiseAt(own).filter(at -> at.isAfter(now)).isPresent();
        return new Limits(money.currency(), usage.dailyUsed(), usage.dailyLimit(),
                usage.weeklyUsed(), usage.weeklyLimit(),
                Money.format(bank.dailyLimit()), Money.format(bank.weeklyLimit()),
                own.dailyNow(now), own.weeklyNow(now),
                waiting ? own.pendingDaily() : null, waiting ? own.pendingWeekly() : null,
                waiting ? own.raiseAt() : null);
    }

    private User currentUser(Principal principal) {
        return users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }
}
