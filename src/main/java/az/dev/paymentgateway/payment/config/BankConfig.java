package az.dev.paymentgateway.payment.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class BankConfig {

    @Bean
    public RestClient restClient() {
        return RestClient.builder().baseUrl("http://localhost:8787").build();
    }

}
