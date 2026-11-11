package az.dev.paymentgateway.payment.util;

import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class RequestHashTest {

    @Test
    public void shouldGenerateSameHashForSameRequest() {
        AuthorizePaymentRequest request = new AuthorizePaymentRequest();
        request.setCardNumber("4111111111111111");
        request.setCvv("123");
        request.setExpiryMonth(12);
        request.setExpiryYear(2030);
        request.setAmount(10000L);
        request.setOrderId("ORDER-001");
        request.setCustomerId("CUSTOMER-001");

        String firstHash = RequestHash.generateHash(request);
        String secondHash = RequestHash.generateHash(request);

        assertEquals(firstHash, secondHash);
    }

    @Test
    public void shouldGenerateDifferentHashForEvenA_SingleChangeInRequest() {
        AuthorizePaymentRequest firstRequest = new AuthorizePaymentRequest();
        firstRequest.setCardNumber("4111111111111111");
        firstRequest.setCvv("124");
        firstRequest.setExpiryMonth(12);
        firstRequest.setExpiryYear(2030);
        firstRequest.setAmount(10000L);
        firstRequest.setOrderId("ORDER-001");
        firstRequest.setCustomerId("CUSTOMER-001");

        AuthorizePaymentRequest secondRequest = new AuthorizePaymentRequest();
        secondRequest.setCardNumber("5111111111111111");
        secondRequest.setCvv("124");
        secondRequest.setExpiryMonth(12);
        secondRequest.setExpiryYear(2030);
        secondRequest.setAmount(10000L);
        secondRequest.setOrderId("ORDER-001");
        secondRequest.setCustomerId("CUSTOMER-001");

        String firstHash = RequestHash.generateHash(firstRequest);
        String secondHash = RequestHash.generateHash(secondRequest);

        assertNotEquals(firstHash, secondHash);
    }

    @Test
    void shouldGenerateDifferentHashForDifferentRequests() {
        AuthorizePaymentRequest firstRequest = new AuthorizePaymentRequest();
        firstRequest.setCardNumber("4111111111111111");
        firstRequest.setExpiryMonth(3);
        firstRequest.setExpiryYear(2050);
        firstRequest.setAmount(10000L);
        firstRequest.setOrderId("ORDER-001");
        firstRequest.setCustomerId("CUSTOMER-001");

        AuthorizePaymentRequest secondRequest = new AuthorizePaymentRequest();
        secondRequest.setCardNumber("8222222222222222");
        secondRequest.setExpiryMonth(12);
        secondRequest.setExpiryYear(2030);
        secondRequest.setAmount(20000L);
        secondRequest.setOrderId("ORDER-006");
        secondRequest.setCustomerId("CUSTOMER-001");

        String firstHash = RequestHash.generateHash(firstRequest);
        String secondHash = RequestHash.generateHash(secondRequest);

        assertNotEquals(firstHash, secondHash);
    }


}