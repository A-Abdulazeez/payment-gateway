package az.dev.paymentgateway.payment.dtos.response;

import az.dev.paymentgateway.payment.enums.PaymentStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class AuthorizePaymentResponse {
    private String orderId;
    private Long paymentId;
    private Long amount;
    private String currency;
    private String authorizationId;
    private PaymentStatus paymentStatus;
    private Instant createdAt;

}
