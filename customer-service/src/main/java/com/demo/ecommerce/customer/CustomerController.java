package com.demo.ecommerce.customer;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.CustomerDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private final InMemoryCustomerRepository repository;

    public CustomerController(InMemoryCustomerRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public ApiResponse<List<CustomerDto>> listCustomers() {
        return ApiResponse.ok(repository.findAll());
    }

    @GetMapping("/{id}")
    public ApiResponse<CustomerDto> getCustomer(@PathVariable String id) {
        return ApiResponse.ok(repository.findById(id));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<CustomerDto>> createOrUpdateCustomer(
            @Valid @RequestBody CustomerDto request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer saved", repository.save(request)));
    }
}
