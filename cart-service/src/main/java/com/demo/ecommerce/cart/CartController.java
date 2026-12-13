package com.demo.ecommerce.cart;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.AddCartItemRequest;
import com.demo.ecommerce.common.dto.CartDto;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/carts")
public class CartController {

    private final InMemoryCartService cartService;

    public CartController(InMemoryCartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping("/{customerId}")
    public ApiResponse<CartDto> getCart(@PathVariable String customerId) {
        return ApiResponse.ok(cartService.getCart(customerId));
    }

    @PostMapping("/{customerId}/items")
    public ApiResponse<CartDto> addItem(
            @PathVariable String customerId,
            @Valid @RequestBody AddCartItemRequest request) {
        return ApiResponse.ok("Item added to cart", cartService.addItem(customerId, request));
    }

    @DeleteMapping("/{customerId}/items/{sku}")
    public ApiResponse<CartDto> removeItem(
            @PathVariable String customerId,
            @PathVariable String sku) {
        return ApiResponse.ok("Item removed from cart", cartService.removeItem(customerId, sku));
    }

    @DeleteMapping("/{customerId}")
    public ApiResponse<CartDto> clearCart(@PathVariable String customerId) {
        return ApiResponse.ok("Cart cleared", cartService.clearCart(customerId));
    }
}
