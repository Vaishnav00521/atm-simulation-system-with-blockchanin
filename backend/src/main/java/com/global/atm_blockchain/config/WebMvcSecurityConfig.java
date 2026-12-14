package com.global.atm_blockchain.config;

import com.global.atm_blockchain.auth.RateLimitInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Applies the rate limit to every route, before any controller code runs. */
@Configuration
public class WebMvcSecurityConfig implements WebMvcConfigurer {

    private final RateLimitInterceptor rateLimit;

    public WebMvcSecurityConfig(RateLimitInterceptor rateLimit) {
        this.rateLimit = rateLimit;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimit).addPathPatterns("/**");
    }
}
