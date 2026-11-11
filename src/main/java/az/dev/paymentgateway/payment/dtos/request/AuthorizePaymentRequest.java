package az.dev.paymentgateway.payment.dtos.request;

import lombok.Getter;
import lombok.Setter;


public class AuthorizePaymentRequest {
    @Getter
    @Setter
    private String cardNumber;

    @Getter
    @Setter
    private String cvv;

    @Getter
    @Setter
    private Integer expiryMonth;

    @Getter
    @Setter
    private Integer expiryYear;

    @Getter
    @Setter
    private Long amount;

    @Getter
    @Setter
    private String orderId;

    @Getter
    @Setter
    private String customerId;

    @Getter
    @Setter
    private String idempotencyKey;
}
