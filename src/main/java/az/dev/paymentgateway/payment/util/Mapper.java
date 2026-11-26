package az.dev.paymentgateway.payment.util;

import az.dev.paymentgateway.payment.bank.BankAuthorizationRequest;
import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.response.AuthorizePaymentResponse;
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
}
