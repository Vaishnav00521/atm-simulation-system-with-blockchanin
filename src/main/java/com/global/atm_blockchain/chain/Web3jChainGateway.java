package com.global.atm_blockchain.chain;

import com.global.atm_blockchain.config.properties.ChainProperties;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.FunctionReturnDecoder;
import org.web3j.abi.TypeReference;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Bool;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.crypto.Credentials;
import org.web3j.crypto.Hash;
import org.web3j.crypto.RawTransaction;
import org.web3j.crypto.TransactionEncoder;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.Request;
import org.web3j.protocol.core.Response;
import org.web3j.protocol.core.methods.request.Transaction;
import org.web3j.protocol.core.methods.response.EthBlock;
import org.web3j.utils.Numeric;

import java.io.IOException;
import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class Web3jChainGateway implements ChainGateway {

    private static final long FALLBACK_TIP = 1_000_000_000L; // 1 gwei

    private final Web3j web3j;
    private final Credentials operator;
    private final String contract;
    private final long configuredChainId;

    public Web3jChainGateway(Web3j web3j, ChainProperties properties) {
        this.web3j = web3j;
        this.operator = Credentials.create(properties.privateKey().strip());
        this.contract = properties.contractAddress().strip();
        this.configuredChainId = properties.chainId();
    }

    @Override
    public long chainId() {
        return send(web3j.ethChainId()).getChainId().longValueExact();
    }

    @Override
    public long pendingNonce() {
        return send(web3j.ethGetTransactionCount(operator.getAddress(), DefaultBlockParameterName.PENDING))
                .getTransactionCount().longValueExact();
    }

    @Override
    public long minedNonce() {
        return send(web3j.ethGetTransactionCount(operator.getAddress(), DefaultBlockParameterName.LATEST))
                .getTransactionCount().longValueExact();
    }

    @Override
    public Fees currentFees() {
        EthBlock.Block block = send(web3j.ethGetBlockByNumber(DefaultBlockParameterName.LATEST, false)).getBlock();
        long tip;
        try {
            tip = send(web3j.ethMaxPriorityFeePerGas()).getMaxPriorityFeePerGas().longValueExact();
        } catch (ChainUnavailableException unsupported) {
            tip = FALLBACK_TIP;
        }
        // Twice the current base fee covers several full blocks of increases
        return new Fees(tip, Math.addExact(Math.multiplyExact(block.getBaseFeePerGas().longValueExact(), 2), tip));
    }

    @Override
    public long estimateGas(Payout payout) {
        Transaction call = Transaction.createFunctionCallTransaction(
                operator.getAddress(), null, null, null, contract, BigInteger.ZERO, data(payout));
        Response<String> response = execute(web3j.ethEstimateGas(call));
        if (response.hasError()) {
            String message = response.getError().getMessage();
            if (message.toLowerCase(Locale.ROOT).contains("revert")) {
                throw new PayoutRefusedException(message);
            }
            throw new ChainUnavailableException("Could not estimate gas: " + message);
        }
        return Numeric.decodeQuantity(response.getResult()).longValueExact();
    }

    @Override
    public SignedTransaction sign(Payout payout, long nonce, long gasLimit, Fees fees) {
        RawTransaction transaction = RawTransaction.createTransaction(
                configuredChainId, BigInteger.valueOf(nonce), BigInteger.valueOf(gasLimit), contract,
                BigInteger.ZERO, data(payout),
                BigInteger.valueOf(fees.maxPriorityFeePerGas()), BigInteger.valueOf(fees.maxFeePerGas()));
        byte[] signed = TransactionEncoder.signMessage(transaction, operator);
        return new SignedTransaction(Numeric.toHexString(Hash.sha3(signed)), Numeric.toHexString(signed));
    }

    @Override
    public Broadcast broadcast(String rawTransaction) {
        Response<String> response = execute(web3j.ethSendRawTransaction(rawTransaction));
        if (!response.hasError()) {
            return Broadcast.ACCEPTED;
        }
        String message = response.getError().getMessage().toLowerCase(Locale.ROOT);
        if (message.contains("already known") || message.contains("already imported")
                || message.contains("known transaction")) {
            return Broadcast.ACCEPTED;
        }
        if (message.contains("nonce too low")) {
            return Broadcast.NONCE_USED;
        }
        throw new ChainUnavailableException("The node refused the transaction: " + response.getError().getMessage());
    }

    @Override
    public Optional<Receipt> receipt(String hash) {
        return send(web3j.ethGetTransactionReceipt(hash)).getTransactionReceipt()
                .map(receipt -> new Receipt(hash, receipt.isStatusOK(), receipt.getBlockNumber().longValueExact()));
    }

    @Override
    public long latestBlock() {
        return send(web3j.ethBlockNumber()).getBlockNumber().longValueExact();
    }

    @Override
    @SuppressWarnings("rawtypes")
    public boolean isPaid(String reference) {
        Function paid = new Function("paid", List.of(bytes32(reference)), List.of(new TypeReference<Bool>() {}));
        String result = send(web3j.ethCall(Transaction.createEthCallTransaction(
                operator.getAddress(), contract, FunctionEncoder.encode(paid)),
                DefaultBlockParameterName.LATEST)).getValue();
        List<Type> decoded = FunctionReturnDecoder.decode(result, paid.getOutputParameters());
        if (decoded.isEmpty()) {
            // No code at that address, so nothing can be concluded
            throw new ChainUnavailableException("The contract did not answer; check ETH_CONTRACT_ADDRESS");
        }
        return (Boolean) decoded.get(0).getValue();
    }

    private static String data(Payout payout) {
        return FunctionEncoder.encode(new Function("payOut",
                List.of(bytes32(payout.reference()), new Address(payout.to()), new Uint256(payout.wei())),
                List.of()));
    }

    private static Bytes32 bytes32(String hex) {
        return new Bytes32(Numeric.hexStringToByteArray(hex));
    }

    private static <R extends Response<?>> R execute(Request<?, R> request) {
        try {
            return request.send();
        } catch (IOException | RuntimeException e) {
            throw new ChainUnavailableException("Cannot reach the blockchain node: " + e.getMessage(), e);
        }
    }

    private static <R extends Response<?>> R send(Request<?, R> request) {
        R response = execute(request);
        if (response.hasError()) {
            throw new ChainUnavailableException("The node returned an error: " + response.getError().getMessage());
        }
        return response;
    }
}
