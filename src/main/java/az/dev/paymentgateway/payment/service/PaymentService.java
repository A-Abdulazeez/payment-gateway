package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.request.CapturePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;

public interface PaymentService {

    AuthorizePaymentResponse authorizePayment(AuthorizePaymentRequest request);
    CapturePaymentResponse capturePayment(Long paymentId, CapturePaymentRequest request, String idempotencyKey);
}
