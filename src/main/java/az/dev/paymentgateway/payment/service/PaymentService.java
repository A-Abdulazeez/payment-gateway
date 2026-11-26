package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;

public interface PaymentService {

    AuthorizePaymentResponse authorizePayment(AuthorizePaymentRequest request);
}
