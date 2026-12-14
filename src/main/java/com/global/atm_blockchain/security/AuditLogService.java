package com.global.atm_blockchain.security;

import com.global.atm_blockchain.fraud.FraudAlerts;
import com.global.atm_blockchain.repository.AuditEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import com.global.atm_blockchain.common.ClientIpResolver;

/**
 * Writes the audit log: sign-ins, refusals, payments and changes to settings. The database
 * allows rows to be added, not changed or removed. Never pass a password, code, key or
 * token in the detail.
 */
@Service
public class AuditLogService {

    private final AuditEventRepository auditEventRepository;

    private final ClientIpResolver clientIpResolver;

    private final FraudAlerts fraud;

    public AuditLogService(AuditEventRepository auditEventRepository, ClientIpResolver clientIpResolver,
                           FraudAlerts fraud) {
        this.fraud = fraud;
        this.auditEventRepository = auditEventRepository;
        this.clientIpResolver = clientIpResolver;
    }

    public void log(String username, String action, String detail, String ipAddress, String outcome) {
        AuditEvent event = new AuditEvent(username, action, detail, origin(ipAddress), outcome);
        auditEventRepository.save(event);
    }

    /*
     * Callers pass "system" when they have no request at hand. If one is being served all the same,
     * the record says where it came from; only jobs keep "system".
     */
    private String origin(String given) {
        if ("system".equals(given)
                && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes current) {
            return clientIpResolver.resolve(current.getRequest());
        }
        return given;
    }

    public void logSuccess(String username, String action, String detail, String ip) {
        log(username, action, detail, ip, "SUCCESS");
    }

    public void logFailure(String username, String action, String detail, String ip) {
        log(username, action, detail, ip, "FAILURE");
        fraud.refusedAttempt(username);
    }
}
