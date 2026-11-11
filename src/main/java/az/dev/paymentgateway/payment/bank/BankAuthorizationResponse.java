package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Setter
@Getter
public class BankAuthorizationResponse {

    @JsonProperty("amount")
    private Long amount;

    @JsonProperty("authorization_id")
    private String authorizationId;

    @JsonProperty("currency")
    private String currency;

    @JsonProperty("status")
    private String status;

    @JsonProperty("created_at")
    private Instant createdAt;

    @JsonProperty("expires_at")
    private Instant expiresAt;

}
