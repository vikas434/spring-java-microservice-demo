package com.demo.ecommerce.payment;

import com.demo.ecommerce.common.dto.PaymentDto;
import com.demo.ecommerce.common.dto.PaymentRequest;
import com.demo.ecommerce.common.exception.BusinessRuleException;
import com.demo.ecommerce.common.exception.ResourceNotFoundException;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryPaymentRepository {

    private final Map<String, PaymentDto> paymentsById = new ConcurrentHashMap<>();
    private final Map<String, String> paymentIdByOrderId = new ConcurrentHashMap<>();

    public synchronized PaymentDto process(PaymentRequest request) {
        String existingId = paymentIdByOrderId.get(request.orderId());
        if (existingId != null) {
            return paymentsById.get(existingId);
        }

        String paymentId = "PAY-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        boolean declined = "DECLINED_CARD".equalsIgnoreCase(request.paymentMethod().trim());
        String status = declined ? "FAILED" : "COMPLETED";
        String txRef = declined
                ? "DECLINED-CARD-AUTH"
                : "TXN-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();

        PaymentDto payment = new PaymentDto(
                paymentId,
                request.orderId(),
                request.customerId(),
                request.amount(),
                request.paymentMethod().trim().toUpperCase(),
                status,
                txRef,
                Instant.now());

        paymentsById.put(paymentId, payment);
        paymentIdByOrderId.put(request.orderId(), paymentId);
        return payment;
    }

    public synchronized PaymentDto refund(String paymentId) {
        PaymentDto existing = findById(paymentId);
        if ("REFUNDED".equals(existing.status())) {
            return existing;
        }
        if (!"COMPLETED".equals(existing.status())) {
            throw new BusinessRuleException("Only COMPLETED payments can be refunded; current=" + existing.status());
        }
        PaymentDto refunded = new PaymentDto(
                existing.id(),
                existing.orderId(),
                existing.customerId(),
                existing.amount(),
                existing.paymentMethod(),
                "REFUNDED",
                existing.transactionRef(),
                Instant.now());
        paymentsById.put(paymentId, refunded);
        return refunded;
    }

    public List<PaymentDto> findAll() {
        return paymentsById.values().stream()
                .sorted(Comparator.comparing(PaymentDto::processedAt).reversed())
                .toList();
    }

    public PaymentDto findById(String id) {
        PaymentDto p = paymentsById.get(id);
        if (p == null) {
            throw new ResourceNotFoundException("Payment not found: " + id);
        }
        return p;
    }

    public PaymentDto findByOrderId(String orderId) {
        String paymentId = paymentIdByOrderId.get(orderId);
        if (paymentId == null) {
            throw new ResourceNotFoundException("No payment found for order: " + orderId);
        }
        return findById(paymentId);
    }
}
