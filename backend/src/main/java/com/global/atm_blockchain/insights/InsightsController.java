package com.global.atm_blockchain.insights;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.account.UserRepository;
import com.global.atm_blockchain.common.ApiException;
import com.global.atm_blockchain.config.properties.ControlsProperties;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.DateTimeException;
import java.time.YearMonth;

/** Read-only figures about the signed-in person's own money. */
@RestController
@RequestMapping("/api/insights")
public class InsightsController {

    private final Insights insights;
    private final UserRepository users;
    private final ControlsProperties switches;

    public InsightsController(Insights insights, UserRepository users, ControlsProperties switches) {
        this.insights = insights;
        this.users = users;
        this.switches = switches;
    }

    /** {@code month} is like 2026-12 and defaults to this month. */
    @GetMapping("/monthly")
    public Insights.Month monthly(Principal principal, @RequestParam(required = false) String month) {
        ControlsProperties.requireOn(switches.insights());
        User user = users.findByUsername(principal.getName())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
        YearMonth asked;
        try {
            asked = month == null || month.isBlank() ? YearMonth.now() : YearMonth.parse(month);
        } catch (DateTimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "month: must look like 2026-12");
        }
        if (asked.getYear() < 2000 || asked.isAfter(YearMonth.now().plusMonths(1))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "month: is out of range");
        }
        return insights.monthly(user.getId(), asked);
    }
}
