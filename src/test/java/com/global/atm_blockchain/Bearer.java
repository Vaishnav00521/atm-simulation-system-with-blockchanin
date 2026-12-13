package com.global.atm_blockchain;

import com.global.atm_blockchain.auth.SessionService;
import com.global.atm_blockchain.model.User;

/** The header a signed-in browser at this address would send. */
final class Bearer {

    private Bearer() {}

    static String of(SessionService sessions, User user, String address) {
        return "Bearer " + sessions.open(user, address, "test").accessToken();
    }
}
