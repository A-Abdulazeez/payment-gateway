package az.dev.paymentgateway.payment.bank;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BankAuthorizationRequest {

    @JsonProperty("card_number")
    private String cardNumber;

    @JsonProperty("cvv")
    private String cvv;

    @JsonProperty("expiry_month")
    private Integer expiryMonth;

    @JsonProperty("expiry_year")
    private Integer expiryYear;

    @JsonProperty("amount")
    private Long amount;


}
