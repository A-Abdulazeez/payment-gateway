package az.dev.paymentgateway.payment.entity;

import az.dev.paymentgateway.payment.enums.PaymentStatus;
import az.dev.paymentgateway.payment.repository.PaymentRepository;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "payments")
public class Payment {

    protected Payment() {}

    public static Payment createAuthorized(String customerId,
                                           String orderId,
                                           Long amount,
                                           String currency,
                                           String authorizationId ) {
        Payment payment = new Payment();
        payment.customerId = customerId;
        payment.orderId = orderId;
        payment.amount = amount;
        payment.currency = currency;
        payment.authorizationId = authorizationId;
        payment.paymentStatus = PaymentStatus.AUTHORIZED;

        return payment;

    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Getter
    private Long id;

    @Column(nullable = false)
    @Getter
    @Setter
    private String customerId;

    @Column(nullable = false)
    @Getter
    @Setter
    private String orderId;

    @Column(nullable = false)
    @Getter
    @Setter
    private Long amount;

    @Column(nullable = false)
    @Getter
    @Setter
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Getter
    private PaymentStatus paymentStatus;

    @Column
    @Getter
    @Setter
    private String authorizationId;

    @Column
    @Getter
    @Setter
    private String captureId;

    @Column
    @Getter
    @Setter
    private String voidId;

    @Column
    @Getter
    @Setter
    private String refundId;

    @Column(nullable = false, updatable = false)
    @Getter
    private Instant createdAt;

    @Column(nullable = false)
    @Getter
    private Instant updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = Instant.now();
        updatedAt = Instant.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    @OneToMany(mappedBy = "payment")
    @Getter
    private List<PaymentHistory> history = new ArrayList<>();


    public void markCaptured(String captureId) {
        if (this.paymentStatus != PaymentStatus.AUTHORIZED) {
            throw new IllegalStateException("Payment status is not AUTHORIZED");
        }
        this.captureId = captureId;
        this.paymentStatus = PaymentStatus.CAPTURED;
    }

    public void markVoided(String voidId) {
        if (this.paymentStatus != PaymentStatus.AUTHORIZED) {
            throw new IllegalStateException("Payment status is not AUTHORIZED");
        }

        this.voidId = voidId;
        this.paymentStatus = PaymentStatus.VOIDED;
    }

    public void markRefunded (String refundId) {
        if (this.paymentStatus != PaymentStatus.CAPTURED) {
            throw new IllegalStateException("Payment status is not CAPTURED");
        }

        this.refundId = refundId;
        this.paymentStatus = PaymentStatus.REFUNDED;
    }



}
