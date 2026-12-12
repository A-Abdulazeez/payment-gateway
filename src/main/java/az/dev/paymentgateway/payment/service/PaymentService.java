package az.dev.paymentgateway.payment.service;

import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.request.CapturePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.RefundPaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.VoidPaymentResponse;

public interface PaymentService {

    AuthorizePaymentResponse authorizePayment(AuthorizePaymentRequest request);
    CapturePaymentResponse capturePayment(Long paymentId, CapturePaymentRequest request, String idempotencyKey);
    VoidPaymentResponse voidPayment(Long paymentId, String idempotencyKey);
    RefundPaymentResponse refundPayment(Long paymentId, String idempotencyKey);
}
