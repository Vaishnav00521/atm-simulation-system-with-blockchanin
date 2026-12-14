package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.exception.ApiException;
import com.global.atm_blockchain.fraud.FraudAlerts;
import com.global.atm_blockchain.security.AuditLogService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;
import java.util.Map;

/** The signed-in person's own fraud alerts. */
@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_PAGE = 1_000_000;

    private final FraudAlerts alerts;
    private final AuditLogService audit;

    public AlertController(FraudAlerts alerts, AuditLogService audit) {
        this.alerts = alerts;
        this.audit = audit;
    }

    public record Page(List<FraudAlerts.Alert> alerts, long unacknowledged) {}

    @GetMapping
    public Page list(Principal principal, @RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "20") int size) {
        return new Page(alerts.of(principal.getName(), pageNumber(page), pageSize(size)),
                alerts.unseen(principal.getName()));
    }

    @PostMapping("/{id}/acknowledge")
    public Map<String, Boolean> acknowledge(Principal principal, @PathVariable long id) {
        if (!alerts.acknowledge(principal.getName(), id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Alert not found");
        }
        audit.logSuccess(principal.getName(), "ALERT_ACKNOWLEDGED", "Alert " + id, "system");
        return Map.of("acknowledged", true);
    }

    static int pageNumber(int page) {
        return Math.min(Math.max(page, 0), MAX_PAGE);
    }

    static int pageSize(int size) {
        return Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
    }
}
