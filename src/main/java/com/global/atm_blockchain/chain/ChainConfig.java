package com.global.atm_blockchain.chain;

import com.global.atm_blockchain.config.properties.ChainProperties;
import okhttp3.OkHttpClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.http.HttpService;

@Configuration
@ConditionalOnProperty(name = "app.chain.enabled", havingValue = "true")
class ChainConfig {

    @Bean(destroyMethod = "shutdown")
    Web3j web3j(ChainProperties properties) {
        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(properties.httpTimeout())
                .readTimeout(properties.httpTimeout())
                .writeTimeout(properties.httpTimeout())
                .build();
        return Web3j.build(new HttpService(properties.rpcUrl(), client));
    }

    @Bean
    ChainGateway chainGateway(Web3j web3j, ChainProperties properties) {
        return new Web3jChainGateway(web3j, properties);
    }
}
