package com.global.atm_blockchain.config.properties;

import com.global.atm_blockchain.common.ApiException;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.http.HttpStatus;

/**
 * Switches for the features that help a person look after their own account. Each can be turned off
 * without a release. Off only stops what is new: a freeze or a lower limit already set stays in force,
 * so that no switch can weaken an account.
 *
 * @param freeze       freezing payments (unfreezing is always possible)
 * @param ownLimits    setting limits below the bank's
 * @param notices      notices, the day-before announcement of a scheduled payment, and skipping one run
 * @param insights     the monthly summary and the offers to make repeating payments a schedule
 * @param lisaExplains the assistant's figures on limits and the month, and its extra context
 */
@ConfigurationProperties("app.controls")
public record ControlsProperties(@DefaultValue("true") boolean freeze,
                                 @DefaultValue("true") boolean ownLimits,
                                 @DefaultValue("true") boolean notices,
                                 @DefaultValue("true") boolean insights,
                                 @DefaultValue("true") boolean lisaExplains) {

    /** For an endpoint of a feature that is switched off: as if it did not exist. */
    public static void requireOn(boolean on) {
        if (!on) {
            throw new ApiException(HttpStatus.NOT_FOUND, "This feature is switched off.");
        }
    }
}
