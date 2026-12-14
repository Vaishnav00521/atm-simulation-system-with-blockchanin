package com.global.atm_blockchain;

import com.global.atm_blockchain.common.ClientIpResolver;
import com.global.atm_blockchain.config.properties.AppProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIpResolverTest {

    private final ClientIpResolver resolver = new ClientIpResolver(new AppProperties(
            new AppProperties.Cors(List.of()),
            new AppProperties.Features(false, false),
            new AppProperties.Security(false),
            new AppProperties.Network(List.of("10.0.0.0/8", "::1/128"), "")));

    private String resolve(String remoteAddress, String... forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddress);
        for (String value : forwardedFor) {
            request.addHeader("X-Forwarded-For", value);
        }
        return resolver.resolve(request);
    }

    @Test
    void directClientCannotChooseItsOwnAddress() {
        assertEquals("203.0.113.7", resolve("203.0.113.7"));
        assertEquals("203.0.113.7", resolve("203.0.113.7", "1.2.3.4"));
    }

    @Test
    void behindAProxyOnlyTheEntryTheProxyAddedCounts() {
        assertEquals("203.0.113.7", resolve("10.0.0.1", "203.0.113.7"));
        assertEquals("203.0.113.7", resolve("10.0.0.1", "1.2.3.4, 203.0.113.7"));
        assertEquals("203.0.113.7", resolve("10.0.0.1", "1.2.3.4, 203.0.113.7, 10.0.0.2"));
        assertEquals("203.0.113.7", resolve("10.0.0.1", "1.2.3.4", "203.0.113.7"));
        assertEquals("2001:db8::1", resolve("0:0:0:0:0:0:0:1", "2001:db8::1"));
    }

    @Test
    void theRewritesAddressIsBelievedOnlyWithItsSecret() {
        ClientIpResolver behindRewrite = new ClientIpResolver(new AppProperties(
                new AppProperties.Cors(List.of()), new AppProperties.Features(false, false),
                new AppProperties.Security(false), new AppProperties.Network(List.of(), "the-shared-secret")));
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.9");
        request.addHeader("X-Real-IP", "203.0.113.7");

        assertEquals("198.51.100.9", behindRewrite.resolve(request));
        request.addHeader("X-Proxy-Secret", "a-guess");
        assertEquals("198.51.100.9", behindRewrite.resolve(request));
        request.removeHeader("X-Proxy-Secret");
        request.addHeader("X-Proxy-Secret", "the-shared-secret");
        assertEquals("203.0.113.7", behindRewrite.resolve(request));
        // Without a secret configured, the header counts for nothing
        assertEquals("198.51.100.9", resolver.resolve(request));
    }

    @Test
    void valuesThatAreNotAddressesAreIgnored() {
        assertEquals("10.0.0.1", resolve("10.0.0.1", "evil.example"));
        assertEquals("10.0.0.1", resolve("10.0.0.1", "999.999.999.999"));
        assertEquals("10.0.0.1", resolve("10.0.0.1", ""));
        assertEquals("10.0.0.2", resolve("10.0.0.1", "<script>, 10.0.0.2"));
    }
}
