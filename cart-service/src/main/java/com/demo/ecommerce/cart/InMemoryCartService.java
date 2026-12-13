package com.demo.ecommerce.cart;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.AddCartItemRequest;
import com.demo.ecommerce.common.dto.CartDto;
import com.demo.ecommerce.common.dto.CartItemDto;
import com.demo.ecommerce.common.dto.ProductDto;
import com.demo.ecommerce.common.exception.BusinessRuleException;
import com.demo.ecommerce.common.exception.ResourceNotFoundException;
import com.demo.ecommerce.common.exception.UpstreamServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class InMemoryCartService {

    private final Map<String, Map<String, CartItemDto>> cartsByCustomer = new ConcurrentHashMap<>();
    private final RestClient productClient;

    public InMemoryCartService(
            RestClient.Builder restClientBuilder,
            @Value("${services.product.url:http://localhost:8081}") String productServiceUrl) {
        this.productClient = restClientBuilder.baseUrl(productServiceUrl).build();
    }

    public synchronized CartDto getCart(String customerId) {
        Map<String, CartItemDto> itemsMap = cartsByCustomer.getOrDefault(customerId, Map.of());
        return toCartDto(customerId, itemsMap);
    }

    public synchronized CartDto addItem(String customerId, AddCartItemRequest request) {
        ProductDto product = fetchProduct(request.sku());
        if (!product.active()) {
            throw new BusinessRuleException("Product is inactive: " + request.sku());
        }

        Map<String, CartItemDto> itemsMap = cartsByCustomer.computeIfAbsent(
                customerId, ignored -> new LinkedHashMap<>());

        CartItemDto existing = itemsMap.get(product.sku());
        int updatedQty = (existing == null ? 0 : existing.quantity()) + request.quantity();
        BigDecimal subtotal = product.price().multiply(BigDecimal.valueOf(updatedQty));

        itemsMap.put(product.sku(), new CartItemDto(
                product.sku(),
                product.name(),
                product.price(),
                updatedQty,
                subtotal));

        return toCartDto(customerId, itemsMap);
    }

    public synchronized CartDto removeItem(String customerId, String sku) {
        Map<String, CartItemDto> itemsMap = cartsByCustomer.get(customerId);
        if (itemsMap == null || itemsMap.remove(sku) == null) {
            throw new ResourceNotFoundException("Item " + sku + " is not in cart for customer " + customerId);
        }
        return toCartDto(customerId, itemsMap);
    }

    public synchronized CartDto clearCart(String customerId) {
        cartsByCustomer.remove(customerId);
        return toCartDto(customerId, Map.of());
    }

    private CartDto toCartDto(String customerId, Map<String, CartItemDto> itemsMap) {
        List<CartItemDto> items = List.copyOf(itemsMap.values());
        BigDecimal total = items.stream()
                .map(CartItemDto::subtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new CartDto(customerId, items, total, Instant.now());
    }

    private ProductDto fetchProduct(String sku) {
        try {
            ApiResponse<ProductDto> response = productClient.get()
                    .uri("/api/products/{sku}", sku)
                    .retrieve()
                    .onStatus(status -> status.value() == 404, (req, res) -> {
                        throw new ResourceNotFoundException("Product not found for SKU: " + sku);
                    })
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        throw new UpstreamServiceException("product-service returned HTTP " + res.getStatusCode());
                    })
                    .body(new ParameterizedTypeReference<>() {});
            if (response == null || response.data() == null) {
                throw new UpstreamServiceException("Empty response from product-service for SKU: " + sku);
            }
            return response.data();
        } catch (ResourceNotFoundException | UpstreamServiceException ex) {
            throw ex;
        } catch (RestClientException ex) {
            throw new UpstreamServiceException("Failed to contact product-service: " + ex.getMessage(), ex);
        }
    }
}
