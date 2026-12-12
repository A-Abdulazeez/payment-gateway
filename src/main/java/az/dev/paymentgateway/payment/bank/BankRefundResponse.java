package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class BankRefundResponse {

    @JsonProperty("refund_id")
    private String refundId;

    @JsonProperty("capture_id")
    private String captureId;

    @JsonProperty("status")
    private String status;

    @JsonProperty("amount")
    private Long amount;

    @JsonProperty("currency")
    private String currency;

    @JsonProperty("refunded_at")
    private Instant refundedAt;
}
