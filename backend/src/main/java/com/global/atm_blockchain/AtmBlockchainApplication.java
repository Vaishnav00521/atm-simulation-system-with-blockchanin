package com.global.atm_blockchain;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class AtmBlockchainApplication {

    public static void main(String[] args) {
        SpringApplication.run(AtmBlockchainApplication.class, args);
    }
}
