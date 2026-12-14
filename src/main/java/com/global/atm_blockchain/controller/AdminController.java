package com.global.atm_blockchain.controller;

import com.global.atm_blockchain.fraud.FraudAlerts;
import com.global.atm_blockchain.ledger.LedgerVerifier;
import com.global.atm_blockchain.security.AuditLogService;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

/** For the administrator only; see SecurityConfig. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final LedgerVerifier verifier;
    private final AuditLogService audit;

    private final FraudAlerts alerts;

    public AdminController(LedgerVerifier verifier, AuditLogService audit, FraudAlerts alerts) {
        this.alerts = alerts;
        this.verifier = verifier;
        this.audit = audit;
    }

    /** Everyone's fraud alerts, newest first. */
    @GetMapping("/alerts")
    public List<FraudAlerts.Alert> alerts(@RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return alerts.all(AlertController.pageNumber(page), AlertController.pageSize(size));
    }

    /** Checks the whole hash chain and every balance, now. */
    @GetMapping("/ledger/verify")
    public LedgerVerifier.Report verify(Principal principal) {
        LedgerVerifier.Report report = verifier.verify();
        audit.logSuccess(principal.getName(), "LEDGER_VERIFY",
                report.intact() ? "Intact, " + report.entries() + " entries" : "PROBLEMS FOUND", "system");
        return report;
    }
}
