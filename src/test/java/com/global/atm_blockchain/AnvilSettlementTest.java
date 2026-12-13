package com.global.atm_blockchain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.global.atm_blockchain.chain.ChainGateway;
import com.global.atm_blockchain.chain.ChainOutbox;
import com.global.atm_blockchain.account.CurrencyCode;
import com.global.atm_blockchain.model.User;
import com.global.atm_blockchain.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Keys;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.http.HttpService;
import org.web3j.utils.Numeric;

import java.math.BigInteger;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Settlement against a real node and the real contract: Anvil in a container, with the
 * contract compiled and deployed by Foundry. Skipped when Docker is not available.
 */
@SpringBootTest(properties = {"app.chain.enabled=true", "app.chain.chain-id=31337"})
class AnvilSettlementTest extends ApiTestSupport {

    private static final BigInteger ETHER = BigInteger.TEN.pow(18);

    private static GenericContainer<?> anvil;
    private static String operatorKey;
    private static String contract;

    @DynamicPropertySource
    static void node(DynamicPropertyRegistry registry) throws Exception {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Docker is not available");
        anvil = new GenericContainer<>("ghcr.io/foundry-rs/foundry:stable")
                .withCommand(new String[]{"anvil --host 0.0.0.0"})
                .withCreateContainerCmdModifier(command -> command.withUser("root"))
                .withExposedPorts(8545)
                .waitingFor(Wait.forLogMessage(".*Listening on.*\\n", 1));
        anvil.withCopyFileToContainer(MountableFile.forHostPath(Path.of("contracts/foundry.toml")),
                "/work/foundry.toml");
        anvil.withCopyFileToContainer(MountableFile.forHostPath(Path.of("contracts/src")), "/work/src");
        anvil.start();

        // A throwaway key, funded on the throwaway chain
        operatorKey = Numeric.toHexStringWithPrefixZeroPadded(Keys.createEcKeyPair().getPrivateKey(), 64);
        setBalance(Credentials.create(operatorKey).getAddress(), BigInteger.valueOf(100).multiply(ETHER));
        String created = run("cd /work && forge create src/GlobalATM.sol:GlobalATM --broadcast --json "
                + "--rpc-url http://127.0.0.1:8545 --private-key " + operatorKey);
        contract = new ObjectMapper().readTree(created.substring(created.indexOf('{'))).get("deployedTo").asText();
        setBalance(contract, BigInteger.TEN.multiply(ETHER));

        registry.add("app.chain.rpc-url", AnvilSettlementTest::rpcUrl);
        registry.add("app.chain.private-key", () -> operatorKey);
        registry.add("app.chain.contract-address", () -> contract);
    }

    @org.junit.jupiter.api.AfterAll
    static void stop() {
        if (anvil != null) {
            anvil.stop();
        }
    }

    @Autowired private ChainOutbox outbox;
    @Autowired private ChainGateway gateway;
    @Autowired private UserRepository users;

    @Test
    void aWithdrawalArrivesInTheWalletExactlyOnce() throws Exception {
        String wallet = newAddress();
        User user = userWithWallet(wallet);

        assertEquals(200, withdraw(user, "0.25", "anvil-1").getStatus());
        outbox.run();
        outbox.run();

        assertEquals("CONFIRMED", status(user));
        assertEquals(ETHER.divide(BigInteger.valueOf(4)), balanceOf(wallet));
        String reference = column(user, "reference");
        assertTrue(gateway.isPaid(reference));

        // The node's own answers to a repeat: the nonce is spent, and the contract will not pay again
        assertEquals(ChainGateway.Broadcast.NONCE_USED, gateway.broadcast(column(user, "raw_transaction")));
        ChainGateway.Payout again = new ChainGateway.Payout(reference, wallet, BigInteger.ONE);
        assertThrows(com.global.atm_blockchain.chain.PayoutRefusedException.class,
                () -> gateway.estimateGas(again));
        assertEquals(ETHER.divide(BigInteger.valueOf(4)), balanceOf(wallet));
    }

    @Test
    void aPausedContractReturnsTheMoneyToTheBalance() throws Exception {
        String wallet = newAddress();
        User user = userWithWallet(wallet);
        run("cast send " + contract + " 'setPaused(bool)' true --rpc-url http://127.0.0.1:8545 --private-key "
                + operatorKey);
        try {
            withdraw(user, "0.25", "anvil-2");
            outbox.run();

            assertEquals("FAILED", status(user));
            assertBalance("1", user, CurrencyCode.ETH);
            assertEquals(BigInteger.ZERO, balanceOf(wallet));
            assertLedgerMatchesBalances();
        } finally {
            run("cast send " + contract + " 'setPaused(bool)' false --rpc-url http://127.0.0.1:8545 --private-key "
                    + operatorKey);
        }
    }

    private User userWithWallet(String wallet) {
        User user = newUser("0", "1");
        user.setWalletAddress(wallet);
        return users.save(user);
    }

    private org.springframework.mock.web.MockHttpServletResponse withdraw(User user, String amount, String key)
            throws Exception {
        return send(user, post("/api/chain/withdrawals").header("Idempotency-Key", key)
                .content("{\"amount\":" + amount + "}"));
    }

    private String status(User user) {
        return column(user, "status");
    }

    private String column(User user, String name) {
        return jdbc.queryForObject("select " + name + " from chain_transfers where user_id = ?",
                String.class, user.getId());
    }

    private static String newAddress() throws Exception {
        return "0x" + Keys.getAddress(Keys.createEcKeyPair());
    }

    private static String rpcUrl() {
        return "http://" + anvil.getHost() + ":" + anvil.getMappedPort(8545);
    }

    private static BigInteger balanceOf(String address) throws Exception {
        Web3j web3j = Web3j.build(new HttpService(rpcUrl()));
        try {
            return web3j.ethGetBalance(address, DefaultBlockParameterName.LATEST).send().getBalance();
        } finally {
            web3j.shutdown();
        }
    }

    private static void setBalance(String address, BigInteger wei) throws Exception {
        run("cast rpc anvil_setBalance " + address + " 0x" + wei.toString(16) + " --rpc-url http://127.0.0.1:8545");
    }

    private static String run(String command) throws Exception {
        ExecResult result = anvil.execInContainer("sh", "-c", command);
        assertEquals(0, result.getExitCode(), result.getStderr());
        return result.getStdout();
    }
}
