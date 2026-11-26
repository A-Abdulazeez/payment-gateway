package az.dev.paymentgateway.payment.entity;

import az.dev.paymentgateway.payment.enums.IdempotencyStatus;
import az.dev.paymentgateway.payment.enums.OperationType;
import jakarta.persistence.*;
import lombok.Getter;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "idempotency_record")
public class IdempotencyRecord {

    protected IdempotencyRecord() {}

    public IdempotencyRecord(String idempotencyKey, OperationType operationType, String requestHash) {
        this.idempotencyKey = idempotencyKey;
        this.operationType = operationType;
        this.requestHash = requestHash;
        this.status = IdempotencyStatus.PROCESSING;
        this.processingStartedAt = Instant.now();
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Getter
    private Long id;

    @Column(nullable = false, unique = true)
    @Getter
    private String idempotencyKey;

    @Column(nullable = false)
    @Getter
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Getter
    private IdempotencyStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Getter
    private OperationType operationType;

    @Column(columnDefinition = "TEXT")
    @Getter
    private String response;

    @Column(nullable = false)
    @Getter
    private Instant createdAt;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", unique = true,  nullable = true)
    @Getter
    private Payment payment;

    public void attachPayment(Payment payment) {
        this.payment = payment;
    }

    @Column(nullable = false)
    @Getter
    private Instant processingStartedAt;

    @Getter
    private UUID processingToken;


    @PrePersist
    protected void onCreate() {
        this.createdAt = Instant.now();
    }

    public void complete(String response) {
        this.response = response;
        this.status = IdempotencyStatus.COMPLETED;
    }

    public void fail() {
        this.status = IdempotencyStatus.FAILED;
    }

    public void restartProcessing() {
        this.status = IdempotencyStatus.PROCESSING;
        this.processingStartedAt = Instant.now();
    }

    public boolean isProcessingExpired() {
        return Duration.between(this.processingStartedAt, Instant.now()).toMinutes() >= 1;
    }

    public void assignProcessingToken(UUID token) {
        this.processingToken = token;
    }

}
