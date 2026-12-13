package com.demo.ecommerce.customer;

import com.demo.ecommerce.common.dto.CustomerDto;
import com.demo.ecommerce.common.exception.ResourceNotFoundException;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Repository
public class InMemoryCustomerRepository {

    private final Map<String, CustomerDto> customersById = new ConcurrentHashMap<>();
    private final AtomicInteger idSequence = new AtomicInteger(1002);

    @PostConstruct
    public void seedCustomers() {
        save(new CustomerDto("CUST-1001", "Aarav Sharma", "aarav.sharma@example.com",
                "42 Residency Road, Bengaluru 560025", "GOLD"));
        save(new CustomerDto("CUST-1002", "Maya Nair", "maya.nair@example.com",
                "18 Marine Drive, Mumbai 400020", "PLATINUM"));
    }

    public List<CustomerDto> findAll() {
        return customersById.values().stream()
                .sorted(Comparator.comparing(CustomerDto::id))
                .toList();
    }

    public CustomerDto findById(String id) {
        CustomerDto customer = customersById.get(id);
        if (customer == null) {
            throw new ResourceNotFoundException("Customer not found: " + id);
        }
        return customer;
    }

    public CustomerDto save(CustomerDto request) {
        String id = (request.id() == null || request.id().isBlank())
                ? "CUST-" + idSequence.incrementAndGet()
                : request.id().trim();
        String tier = (request.tier() == null || request.tier().isBlank())
                ? "STANDARD"
                : request.tier().trim().toUpperCase();
        CustomerDto customer = new CustomerDto(
                id, request.name(), request.email(), request.shippingAddress(), tier);
        customersById.put(id, customer);
        return customer;
    }
}
