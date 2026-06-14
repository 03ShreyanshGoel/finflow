package com.finflow.walletservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI walletServiceOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("FinFlow Wallet Service")
                        .description("Wallet balances, ledger, transfers and transaction history.")
                        .version("1.0.0"));
    }
}
