package az.dev.paymentgateway.payment.util;

import az.dev.paymentgateway.payment.bank.BankAuthorizationRequest;
import az.dev.paymentgateway.payment.bank.BankCaptureResponse;
import az.dev.paymentgateway.payment.bank.BankRefundResponse;
import az.dev.paymentgateway.payment.bank.BankVoidResponse;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.CapturePaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.RefundPaymentResponse;
import az.dev.paymentgateway.payment.dtos.response.VoidPaymentResponse;
import az.dev.paymentgateway.payment.entity.Payment;

public class Mapper {

    public static BankAuthorizationRequest map(AuthorizePaymentRequest request) {
        BankAuthorizationRequest bankAuthorizationRequest = new BankAuthorizationRequest();
        bankAuthorizationRequest.setCardNumber(request.getCardNumber());
        bankAuthorizationRequest.setAmount(request.getAmount());
        bankAuthorizationRequest.setCvv(request.getCvv());
        bankAuthorizationRequest.setExpiryMonth(request.getExpiryMonth());
        bankAuthorizationRequest.setExpiryYear(request.getExpiryYear());

        return bankAuthorizationRequest;
    }

    public static AuthorizePaymentResponse map(Payment payment) {
        AuthorizePaymentResponse authorizePaymentResponse = new AuthorizePaymentResponse();
        authorizePaymentResponse.setPaymentId(payment.getId());
        authorizePaymentResponse.setAmount(payment.getAmount());
        authorizePaymentResponse.setCurrency(payment.getCurrency());
        authorizePaymentResponse.setAuthorizationId(payment.getAuthorizationId());
        authorizePaymentResponse.setCreatedAt(payment.getCreatedAt());
        authorizePaymentResponse.setOrderId(payment.getOrderId());
        authorizePaymentResponse.setPaymentStatus(payment.getPaymentStatus());

        return authorizePaymentResponse;
    }

    public static CapturePaymentResponse map(Payment payment, BankCaptureResponse response) {
        CapturePaymentResponse capturePaymentResponse = new CapturePaymentResponse();
        capturePaymentResponse.setPaymentId(payment.getId());
        capturePaymentResponse.setAmount(payment.getAmount());
        capturePaymentResponse.setCurrency(payment.getCurrency());
        capturePaymentResponse.setAuthorizationId(payment.getAuthorizationId());
        capturePaymentResponse.setOrderId(payment.getOrderId());
        capturePaymentResponse.setPaymentStatus(payment.getPaymentStatus());
        capturePaymentResponse.setCaptureId(response.getCaptureId());
        capturePaymentResponse.setCapturedAt(response.getCapturedAt());
        return capturePaymentResponse;

    }

    public static VoidPaymentResponse map(Payment payment, BankVoidResponse response) {
        VoidPaymentResponse  voidPaymentResponse = new VoidPaymentResponse();
        voidPaymentResponse.setPaymentId(payment.getId());
        voidPaymentResponse.setAmount(payment.getAmount());
        voidPaymentResponse.setCurrency(payment.getCurrency());
        voidPaymentResponse.setAuthorizationId(payment.getAuthorizationId());
        voidPaymentResponse.setOrderId(payment.getOrderId());
        voidPaymentResponse.setPaymentStatus(payment.getPaymentStatus());
        voidPaymentResponse.setVoidId(response.getVoidId());
        voidPaymentResponse.setVoidedAt(response.getVoidedAt());

        return voidPaymentResponse;
    }

    public static RefundPaymentResponse map(Payment payment, BankRefundResponse response) {
        RefundPaymentResponse refundPaymentResponse = new RefundPaymentResponse();
        refundPaymentResponse.setPaymentId(payment.getId());
        refundPaymentResponse.setAmount(payment.getAmount());
        refundPaymentResponse.setCurrency(payment.getCurrency());
        refundPaymentResponse.setOrderId(payment.getOrderId());
        refundPaymentResponse.setPaymentStatus(payment.getPaymentStatus());
        refundPaymentResponse.setCaptureId(payment.getCaptureId());
        refundPaymentResponse.setRefundId(response.getRefundId());
        refundPaymentResponse.setRefundedAt(response.getRefundedAt());

        return refundPaymentResponse;
    }
}
