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

    @Test
    public void shouldSendCaptureRequestSuccessfully() {
        String key = "capture-test-001";

        BankCaptureRequest request = new BankCaptureRequest();
        request.setAuthorizationId("auth_test_001");
        request.setAmount(10000L);

        mockServer.expect(requestTo("http://localhost:8787/api/v1/captures"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", key))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.authorization_id").value("auth_test_001"))
                .andExpect(jsonPath("$.amount").value(10000))
                .andRespond(withSuccess("""
                    {
                        "capture_id": "cap_test_001",
                        "authorization_id": "auth_test_001",
                        "status": "captured",
                        "amount": 10000,
                        "currency": "USD",
                        "captured_at": "2026-12-04T10:00:00Z"
                    }
                    """, MediaType.APPLICATION_JSON));

        BankCaptureResponse response = bankClient.capture(request, key);

        assertNotNull(response);
        assertEquals("cap_test_001", response.getCaptureId());
        assertEquals("auth_test_001", response.getAuthorizationId());
        assertEquals("captured", response.getStatus());
        assertEquals(10000L, response.getAmount());
        assertEquals("USD", response.getCurrency());

        mockServer.verify();
    }

    @Test
    public void shouldThrowWhenBankRejectsCapture() {
        String key = "capture-rejected-001";

        BankCaptureRequest request = new BankCaptureRequest();
        request.setAuthorizationId("auth_test_001");
        request.setAmount(10000L);

        mockServer.expect(requestTo("http://localhost:8787/api/v1/captures"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", key))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThrows(HttpClientErrorException.class,
                () -> bankClient.capture(request, key));

        mockServer.verify();
    }

    @Test
    public void shouldSendVoidRequestSuccessfully() {
        String key = "void-test-001";

        BankVoidRequest request = new BankVoidRequest("auth_test_001");

        mockServer.expect(requestTo("http://localhost:8787/api/v1/voids"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", key))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.authorization_id").value("auth_test_001"))
                .andRespond(withSuccess("""
                {
                    "void_id": "void_test_001",
                    "authorization_id": "auth_test_001",
                    "status": "voided",
                    "voided_at": "2026-12-07T10:00:00Z"
                }
                """, MediaType.APPLICATION_JSON));

        BankVoidResponse response = bankClient.voidPayment(request, key);

        assertNotNull(response);
        assertEquals("void_test_001", response.getVoidId());
        assertEquals("auth_test_001", response.getAuthorizationId());
        assertEquals("voided", response.getStatus());
        assertNotNull(response.getVoidedAt());

        mockServer.verify();
    }

    @Test
    public void shouldThrowWhenBankRejectsVoid() {
        String key = "void-rejected-001";

        BankVoidRequest request = new BankVoidRequest("auth_test_001");

        mockServer.expect(requestTo("http://localhost:8787/api/v1/voids"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", key))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThrows(HttpClientErrorException.class, () -> bankClient.voidPayment(request, key));

        mockServer.verify();
    }

    @Test
    public void shouldSendRefundRequestSuccessfully() {
        String key = "refund-test-001";

        BankRefundRequest request = new BankRefundRequest();
        request.setCaptureId("cap_test_001");
        request.setAmount(10000L);

        mockServer.expect(requestTo("http://localhost:8787/api/v1/refunds"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", key))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.capture_id").value("cap_test_001"))
                .andExpect(jsonPath("$.amount").value(10000))
                .andRespond(withSuccess("""
                {
                    "refund_id": "ref_test_001",
                    "capture_id": "cap_test_001",
                    "status": "refunded",
                    "amount": 10000,
                    "currency": "USD",
                    "refunded_at": "2026-12-12T10:00:00Z"
                }
                """, MediaType.APPLICATION_JSON));

        BankRefundResponse response = bankClient.refund(request, key);

        assertNotNull(response);
        assertEquals("ref_test_001", response.getRefundId());
        assertEquals("cap_test_001", response.getCaptureId());
        assertEquals("refunded", response.getStatus());
        assertEquals(10000L, response.getAmount());
        assertEquals("USD", response.getCurrency());
        assertNotNull(response.getRefundedAt());

        mockServer.verify();
    }

    @Test
    public void shouldThrowWhenBankRejectsRefund() {
        String key = "refund-rejected-001";

        BankRefundRequest request = new BankRefundRequest();
        request.setCaptureId("cap_test_001");
        request.setAmount(10000L);

        mockServer.expect(requestTo("http://localhost:8787/api/v1/refunds"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", key))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThrows(HttpClientErrorException.class, () -> bankClient.refund(request, key));

        mockServer.verify();
    }


}