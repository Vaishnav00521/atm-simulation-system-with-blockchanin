package com.global.atm_blockchain.common;

import com.global.atm_blockchain.config.properties.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds the address of the real client. X-Forwarded-For is only believed when the request
 * came from a trusted proxy, and it is read from the right: each proxy appends the address
 * it saw, so anything further left was written by the client and can be made up.
 *
 * <p>Requests forwarded by the web host's rewrite come from the host's own addresses. That
 * rewrite adds a shared secret, and only with it is the visitor's address it names taken.
 */
@Component
public class ClientIpResolver {

    private static final Pattern IPV4 = Pattern.compile(
            "((25[0-5]|2[0-4]\\d|1?\\d?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1?\\d?\\d)");
    private static final Pattern IPV6 = Pattern.compile("(?=.*:)[0-9A-Fa-f:.]{2,45}");

    public static final String SECRET_HEADER = "X-Proxy-Secret";

    private final List<IpAddressMatcher> trustedProxies;
    private final byte[] proxySecret;

    public ClientIpResolver(AppProperties properties) {
        this.trustedProxies = properties.network().trustedProxies().stream()
                .map(String::trim)
                .filter(range -> !range.isEmpty())
                .map(IpAddressMatcher::new)
                .toList();
        this.proxySecret = properties.network().proxySecret().strip().getBytes(StandardCharsets.UTF_8);
    }

    public String resolve(HttpServletRequest request) {
        String visitor = fromRewrite(request);
        if (visitor != null) {
            return visitor;
        }
        String client = request.getRemoteAddr();

        List<String> forwarded = new ArrayList<>();
        for (String header : Collections.list(request.getHeaders("X-Forwarded-For"))) {
            Collections.addAll(forwarded, header.split(","));
        }

        for (int i = forwarded.size() - 1; i >= 0 && isTrustedProxy(client); i--) {
            String previousHop = forwarded.get(i).trim();
            if (!isIpAddress(previousHop)) {
                break;
            }
            client = previousHop;
        }
        return client;
    }

    private String fromRewrite(HttpServletRequest request) {
        String presented = request.getHeader(SECRET_HEADER);
        if (proxySecret.length == 0 || presented == null
                || !MessageDigest.isEqual(proxySecret, presented.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        for (String name : List.of("X-Vercel-Forwarded-For", "X-Real-IP")) {
            String value = request.getHeader(name);
            if (value != null) {
                String first = value.split(",", 2)[0].trim();
                if (isIpAddress(first)) {
                    return first;
                }
            }
        }
        return null;
    }

    private boolean isTrustedProxy(String address) {
        return isIpAddress(address) && trustedProxies.stream().anyMatch(range -> range.matches(address));
    }

    /** Checked before matching so that a header value is never treated as a host name to look up. */
    private static boolean isIpAddress(String value) {
        return value != null && (IPV4.matcher(value).matches() || IPV6.matcher(value).matches());
    }
}
