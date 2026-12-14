package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Sessions and the refresh cookie.
 *
 * @param accessTokenTtl  how long an access token is accepted
 * @param refreshTokenTtl the idle timeout: how long a session survives with no sign of the
 *                        person (see SessionService.keepAlive)
 * @param sessionMaxAge   the longest a session lasts however active the person is
 * @param rotationGrace   how long the just-replaced refresh token still works, for
 *                        two tabs refreshing at the same moment
 * @param bindAccessTokenToIp refuse an access token presented from another address
 * @param approvalTtl     how long an approval of a payment may wait to be used
 * @param adminUsername   the account that is the administrator; empty for none
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
        @DefaultValue("10m") Duration accessTokenTtl,
        @DefaultValue("10m") Duration refreshTokenTtl,
        @DefaultValue("30d") Duration sessionMaxAge,
        @DefaultValue("10s") Duration rotationGrace,
        @DefaultValue("true") boolean bindAccessTokenToIp,
        @DefaultValue("3m") Duration approvalTtl,
        @DefaultValue("") String adminUsername,
        @DefaultValue Cookie cookie) {

    public record Cookie(
            @DefaultValue("true") boolean secure,
            @DefaultValue("Strict") String sameSite,
            @DefaultValue("false") boolean partitioned) {}
}
