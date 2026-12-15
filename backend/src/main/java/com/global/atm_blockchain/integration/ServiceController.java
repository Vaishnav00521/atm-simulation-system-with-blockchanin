package com.global.atm_blockchain.integration;

import com.global.atm_blockchain.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * What the Cashflow Platform may ask of the bank. Only a signed request reaches here (see
 * ServiceAuthFilter); a person's token never does.
 */
@RestController
@RequestMapping("/api/v1/service")
public class ServiceController {

    public record RedeemRequest(String code, Long businessId) {}

    private final IntegrationLinks links;

    public ServiceController(IntegrationLinks links) {
        this.links = links;
    }

    @PostMapping("/links/redeem")
    public IntegrationLinks.Link redeem(@RequestBody RedeemRequest request) {
        if (request == null || request.businessId() == null || request.businessId() < 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "businessId: is required");
        }
        return links.redeem(request.code(), request.businessId()).orElseThrow(IntegrationLinks::notFound);
    }

    @PostMapping("/links/{linkId}/disconnect")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disconnect(@PathVariable UUID linkId) {
        links.disconnectedByPeer(linkId);
    }
}
