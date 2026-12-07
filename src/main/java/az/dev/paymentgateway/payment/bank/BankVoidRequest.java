package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;

public record BankVoidRequest(@JsonProperty("authorization_id") String authorizationId) {
}
