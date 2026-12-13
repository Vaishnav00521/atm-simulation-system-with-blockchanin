package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Settlement of withdrawals on an Ethereum network. Real-money mainnet is refused:
 * this application is a demonstration.
 *
 * @param privateKey      the operator key that signs payouts (ETH_PRIVATE_KEY)
 * @param contractAddress the deployed GlobalATM contract (tools/deploy.mjs writes it)
 * @param explorerUrl     block explorer base URL, empty when there is none
 * @param confirmations   blocks, counting the one that holds it, before a payout is final
 * @param rebroadcastAfter send an unseen transaction again after this long
 * @param replaceAfter    offer higher fees for one not mined after this long
 */
@ConfigurationProperties("app.chain")
public record ChainProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("http://127.0.0.1:8545") String rpcUrl,
        @DefaultValue("31337") long chainId,
        @DefaultValue("") String contractAddress,
        @DefaultValue("") String privateKey,
        @DefaultValue("Local chain") String networkName,
        @DefaultValue("") String explorerUrl,
        @DefaultValue("1") int confirmations,
        @DefaultValue("0.5") BigDecimal maxWithdrawal,
        @DefaultValue("60s") Duration httpTimeout,
        @DefaultValue("1m") Duration rebroadcastAfter,
        @DefaultValue("10m") Duration replaceAfter) {

    private static final long MAINNET = 1;
    private static final Pattern ADDRESS = Pattern.compile("0x[0-9a-fA-F]{40}");
    private static final Pattern KEY = Pattern.compile("(0x)?[0-9a-fA-F]{64}");

    public ChainProperties {
        if (enabled) {
            if (chainId == MAINNET) {
                throw new IllegalStateException("Ethereum mainnet is not supported (app.chain.chain-id=1)");
            }
            if (!KEY.matcher(privateKey.strip()).matches()) {
                throw new IllegalStateException("ETH_PRIVATE_KEY is not set or is not a private key, "
                        + "but on-chain withdrawals are enabled");
            }
            if (!ADDRESS.matcher(contractAddress.strip()).matches()) {
                throw new IllegalStateException("ETH_CONTRACT_ADDRESS is not set or is not an address, "
                        + "but on-chain withdrawals are enabled");
            }
        }
    }

    @Override
    public String toString() {
        // Keeps the key out of logs and error reports
        return "ChainProperties[enabled=" + enabled + ", chainId=" + chainId + ", contract=" + contractAddress + "]";
    }
}
