package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
public class BankVoidResponse {

    @JsonProperty("authorization_id")
    private String authorizationId;

    @JsonProperty("void_id")
    private String voidId;

    @JsonProperty("voided_at")
    private Instant voidedAt;

    @JsonProperty("status")
    private String status;
}
