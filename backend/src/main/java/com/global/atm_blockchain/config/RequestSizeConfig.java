package com.global.atm_blockchain.config;

import com.fasterxml.jackson.core.StreamReadConstraints;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * No request of this application comes near this size. Without a limit a caller could make
 * the server read and hold megabytes before any field is looked at.
 */
@Configuration
public class RequestSizeConfig {

    // Also bounds what is read from the model, whose answers are far smaller
    private static final long MAX_JSON_BYTES = 256 * 1024;

    @Bean
    Jackson2ObjectMapperBuilderCustomizer limitJsonSize() {
        return builder -> builder.postConfigurer(mapper -> mapper.getFactory().setStreamReadConstraints(
                StreamReadConstraints.builder().maxDocumentLength(MAX_JSON_BYTES).build()));
    }
}
