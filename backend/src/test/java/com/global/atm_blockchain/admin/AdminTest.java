package com.global.atm_blockchain.admin;

import com.global.atm_blockchain.account.RegistrationService;
import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.auth.AdminAccount;
import com.global.atm_blockchain.support.AuthTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.mock.web.MockHttpServletResponse;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** The one administrator, named by a setting, and what only they may do. */
@TestPropertySource(properties = "app.auth.admin-username=" + AdminTest.ADMIN)
class AdminTest extends AuthTestSupport {

    static final String ADMIN = "bank-admin";
    private static final String VERIFY = "/api/admin/ledger/verify";

    @Autowired private AdminAccount adminAccount;
    @Autowired private RegistrationService registration;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void theNamedAccountIsTheOnlyOneThatMayCheckTheLedger() throws Exception {
        // Nobody can grab the name while it is reserved
        assertStatus(400, register(new Browser(), ADMIN.toUpperCase(), PASSWORD, PASSWORD));

        User owner = new User();
        owner.setUsername(ADMIN);
        owner.setPassword(passwordEncoder.encode(PASSWORD));
        registration.register(owner, BigDecimal.ZERO);
        Browser ordinary = registered(newUsername());
        adminAccount.apply();
        Browser admin = new Browser();
        assertStatus(200, admin.login(ADMIN, PASSWORD));

        assertStatus(403, ordinary.send(get(VERIFY)));
        assertStatus(401, new Browser().send(get(VERIFY)));
        MockHttpServletResponse report = admin.send(get(VERIFY));
        assertStatus(200, report);
        assertTrue(read(report).get("problems").isEmpty());
        assertEquals("ADMIN", user(ADMIN).getRole());

        assertStatus(403, ordinary.send(get("/api/admin/security/blocked")));
        assertStatus(200, admin.send(get("/api/admin/security/blocked")));
    }
}
