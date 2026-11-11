package az.dev.paymentgateway.payment.bank;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

public class BankClientTest {

    private BankClient bankClient;
    private MockRestServiceServer mockServer;


    @BeforeEach
    public void setUp() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("http://localhost:8787");

        mockServer = MockRestServiceServer.bindTo(builder).build();
        bankClient = new BankClient(builder.build());
    }

    @Test
    public void shouldAuthorizePaymentSuccessfully() {
        BankAuthorizationRequest request = new BankAuthorizationRequest();
        request.setCardNumber("4111111111111111");
        request.setCvv("123");
        request.setExpiryMonth(12);
        request.setExpiryYear(2030);
        request.setAmount(10000L);

        mockServer.expect(requestTo("http://localhost:8787/api/v1/authorizations"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "auth-test-001"))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andRespond(withSuccess("""
                    {
                        "amount": 10000,
                        "authorization_id": "auth_test_001",
                        "currency": "USD",
                        "status": "approved",
                        "created_at": "2026-11-11T08:37:38Z",
                        "expires_at": "2026-11-18T08:37:38Z"
                    }
                    """, MediaType.APPLICATION_JSON));

        BankAuthorizationResponse response = bankClient.authorize(request, "auth-test-001");

        assertNotNull(response);
        assertEquals("auth_test_001", response.getAuthorizationId());
        assertEquals(10000L, response.getAmount());
        assertEquals("USD", response.getCurrency());
        assertEquals("approved", response.getStatus());

        mockServer.verify();
    }

    @Test
    public void shouldThrowExceptionWhenBankRejectsRequest() {
        BankAuthorizationRequest request = new BankAuthorizationRequest();

        mockServer.expect(requestTo("http://localhost:8787/api/v1/authorizations"))
                .andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                            {
                                "error": "insufficient_funds",
                                "message": "insufficient funds"
                            }
                            """));

        assertThrows(HttpClientErrorException.class,
                () -> bankClient.authorize(request, "auth-insufficient-001"));

        mockServer.verify();
    }


}