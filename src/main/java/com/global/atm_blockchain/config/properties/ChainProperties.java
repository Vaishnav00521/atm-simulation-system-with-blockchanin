package com.global.atm_blockchain.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Set;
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

    // Anvil, Ganache, Sepolia, Holesky and Hoodi. The bank's money is made up, so it may never
    // be paid out on a network where ether is worth something.
    private static final Set<Long> TEST_NETWORKS = Set.of(31337L, 1337L, 11155111L, 17000L, 560048L);
    private static final Pattern ADDRESS = Pattern.compile("0x[0-9a-fA-F]{40}");
    private static final Pattern KEY = Pattern.compile("(0x)?[0-9a-fA-F]{64}");

    public ChainProperties {
        if (enabled) {
            if (!TEST_NETWORKS.contains(chainId)) {
                throw new IllegalStateException("Only test networks are supported, not mainnet or "
                        + "app.chain.chain-id=" + chainId);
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
