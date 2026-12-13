package com.demo.ecommerce.product;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.ProductDto;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final InMemoryProductRepository repository;

    public ProductController(InMemoryProductRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public ApiResponse<List<ProductDto>> listProducts(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q) {
        return ApiResponse.ok(repository.findAll(category, q));
    }

    @GetMapping("/{sku}")
    public ApiResponse<ProductDto> getProduct(@PathVariable String sku) {
        return ApiResponse.ok(repository.findBySku(sku));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ProductDto>> upsertProduct(@Valid @RequestBody ProductDto request) {
        ProductDto saved = repository.save(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product saved", saved));
    }

    @DeleteMapping("/{sku}")
    public ApiResponse<Void> deleteProduct(@PathVariable String sku) {
        repository.deleteBySku(sku);
        return ApiResponse.ok("Product deleted", null);
    }
}
