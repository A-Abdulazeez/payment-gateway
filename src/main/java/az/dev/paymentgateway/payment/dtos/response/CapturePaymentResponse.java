package az.dev.paymentgateway.payment.dtos.response;

import az.dev.paymentgateway.payment.enums.PaymentStatus;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class CapturePaymentResponse {

    private Long paymentId;
    private String orderId;
    private String authorizationId;
    private Long amount;
    private String currency;
    private String captureId;
    private PaymentStatus paymentStatus;
    private Instant capturedAt;
}
