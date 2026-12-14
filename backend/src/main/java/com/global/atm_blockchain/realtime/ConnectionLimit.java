package com.global.atm_blockchain.realtime;

import java.util.HashMap;
import java.util.Map;

/** How many live connections one user may hold open at a time. */
class ConnectionLimit {

    private final int perUser;
    private final Map<String, String> userOfSession = new HashMap<>();
    // Kept alongside, so that opening one does not mean looking through everyone's
    private final Map<String, Integer> openBy = new HashMap<>();

    ConnectionLimit(int perUser) {
        this.perUser = perUser;
    }

    synchronized boolean open(String sessionId, String username) {
        if (openBy.getOrDefault(username, 0) >= perUser) {
            return false;
        }
        String before = userOfSession.put(sessionId, username);
        if (before != null) {
            forget(before);
        }
        openBy.merge(username, 1, Integer::sum);
        return true;
    }

    synchronized void close(String sessionId) {
        String username = userOfSession.remove(sessionId);
        if (username != null) {
            forget(username);
        }
    }

    private void forget(String username) {
        openBy.computeIfPresent(username, (name, open) -> open > 1 ? open - 1 : null);
    }
}
