package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BankRefundRequest {

    @JsonProperty("capture_id")
    private String captureId;

    @JsonProperty("amount")
    private Long amount;
}
