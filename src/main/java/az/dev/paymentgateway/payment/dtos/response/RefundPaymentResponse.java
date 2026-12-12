package az.dev.paymentgateway.payment.dtos.response;

import az.dev.paymentgateway.payment.enums.PaymentStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class RefundPaymentResponse {

    private Long paymentId;
    private String orderId;
    private PaymentStatus paymentStatus;
    private String refundId;
    private String currency;
    private String captureId;
    private Long amount;
    private Instant refundedAt;
}
