package az.dev.paymentgateway.payment.bank;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class BankClient {

    private final RestClient restClient;

    public BankClient(RestClient restClient) {
        this.restClient = restClient;
    }
}
