package com.global.atm_blockchain.realtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectionLimitTest {

    @Test
    void oneUserCannotHoldEndlessConnectionsAndClosingFreesOne() {
        ConnectionLimit limit = new ConnectionLimit(2);
        assertTrue(limit.open("a", "asha"));
        assertTrue(limit.open("b", "asha"));
        assertFalse(limit.open("c", "asha"));
        assertTrue(limit.open("d", "ravi"), "another user has their own allowance");
        limit.close("a");
        assertTrue(limit.open("c", "asha"));
    }
}
