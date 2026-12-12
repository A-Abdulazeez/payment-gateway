package az.dev.paymentgateway.payment.bank;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class BankClient {

    private final RestClient restClient;

    public BankClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public BankAuthorizationResponse authorize(BankAuthorizationRequest bankAuthorizationRequest, String idempotencyKey) {
        return restClient.post()
                .uri("/api/v1/authorizations")
                .header("Idempotency-Key", idempotencyKey)
                .body(bankAuthorizationRequest)
                .retrieve()
                .body(BankAuthorizationResponse.class);
    }

    public BankCaptureResponse capture(BankCaptureRequest bankCaptureRequest, String idempotencyKey) {
        return restClient.post()
                .uri("/api/v1/captures")
                .header("Idempotency-Key", idempotencyKey)
                .body(bankCaptureRequest)
                .retrieve()
                .body(BankCaptureResponse.class);
    }

    public BankVoidResponse voidPayment(BankVoidRequest bankVoidRequest, String idempotencyKey) {
        return restClient.post()
                .uri("/api/v1/voids")
                .header("Idempotency-Key", idempotencyKey)
                .body(bankVoidRequest)
                .retrieve()
                .body(BankVoidResponse.class);
    }

    public BankRefundResponse refund(BankRefundRequest bankRefundRequest, String idempotencyKey) {
        return restClient.post()
                .uri("/api/v1/refunds")
                .header("Idempotency-Key", idempotencyKey)
                .body(bankRefundRequest)
                .retrieve()
                .body(BankRefundResponse.class);
    }
}
