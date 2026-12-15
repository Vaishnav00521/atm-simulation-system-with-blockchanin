package app.cashflow.auth;

import app.cashflow.common.Db;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes what sign-in no longer needs. Old codes carry phone and network addresses, so
 * they are kept only as long as the daily limit looks back.
 */
@Component
public class Cleanup {

    private final Db db;

    public Cleanup(Db db) {
        this.db = db;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT6H")
    public void run() {
        var now = db.now();
        db.sql("delete from otp_codes where created_at < ?").params(now.minusDays(2)).update();
        db.sql("delete from sessions where expires_at < ? or revoked_at < ?")
                .params(now, now.minusDays(30)).update();
    }
}
