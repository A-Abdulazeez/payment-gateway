package az.dev.paymentgateway.payment.bank;


import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BankCaptureRequest {

    @JsonProperty("authorization_id")
    private String authorizationId;

    @JsonProperty("amount")
    private Long amount;
}
