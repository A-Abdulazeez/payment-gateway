package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class BankCaptureResponse {

    @JsonProperty("capture_id")
    private String captureId;

    @JsonProperty("authorization_id")
    private String authorizationId;

    @JsonProperty("status")
    private String status;

    @JsonProperty("amount")
    private Long amount;

    @JsonProperty("currency")
    private String currency;

    @JsonProperty("captured_at")
    private Instant capturedAt;
}
