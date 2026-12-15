package com.global.atm_blockchain.support;

import com.global.atm_blockchain.account.User;
import com.global.atm_blockchain.auth.SessionService;

/** The header a signed-in browser at this address would send. */
public final class Bearer {

    private Bearer() {}

    public static String of(SessionService sessions, User user, String address) {
        return "Bearer " + sessions.open(user, address, "test").accessToken();
    }
}
