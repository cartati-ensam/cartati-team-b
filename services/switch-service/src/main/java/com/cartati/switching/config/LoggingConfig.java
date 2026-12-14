package com.cartati.switching.config;

import com.cartati.common.logging.TransactionIdMdcFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class LoggingConfig {

    @Bean
    TransactionIdMdcFilter transactionIdMdcFilter() {
        return new TransactionIdMdcFilter();
    }
}
