package az.dev.paymentgateway.payment.util;

import az.dev.paymentgateway.payment.dtos.request.AuthorizePaymentRequest;
import az.dev.paymentgateway.payment.dtos.request.CapturePaymentRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public class RequestHash {

    public static String generateHash(AuthorizePaymentRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append(request.getCardNumber()).append('|')
        .append(request.getExpiryMonth()).append('|')
        .append(request.getExpiryYear()).append('|')
        .append(request.getAmount()).append('|')
        .append(request.getOrderId()).append('|')
        .append(request.getCustomerId());

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");

            byte [] hashedBytes = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hashedBytes);
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);

        }


    }

    public static String generateHash(CapturePaymentRequest request, Long paymentId) {
        StringBuilder sb = new StringBuilder();
        sb.append(request.amount()).append('|').append(paymentId);

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");

            byte [] hashedBytes = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hashedBytes);
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);

        }


    }

    public static String generateHash(Long paymentId) {
        String value = String.valueOf(paymentId);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");

            byte [] hashedBytes = md.digest(value.toString().getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hashedBytes);
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }

    }
}
