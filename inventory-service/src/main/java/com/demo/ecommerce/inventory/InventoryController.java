package com.demo.ecommerce.inventory;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.InventoryDto;
import com.demo.ecommerce.common.dto.ReplenishStockRequest;
import com.demo.ecommerce.common.dto.ReserveStockRequest;
import com.demo.ecommerce.common.dto.StockReservationDto;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    private final InMemoryInventoryRepository repository;

    public InventoryController(InMemoryInventoryRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public ApiResponse<List<InventoryDto>> listAll() {
        return ApiResponse.ok(repository.findAll());
    }

    @GetMapping("/{sku}")
    public ApiResponse<InventoryDto> getBySku(@PathVariable String sku) {
        return ApiResponse.ok(repository.findBySku(sku));
    }

    @PostMapping("/{sku}/replenish")
    public ApiResponse<InventoryDto> replenish(
            @PathVariable String sku,
            @Valid @RequestBody ReplenishStockRequest request) {
        return ApiResponse.ok("Stock replenished", repository.replenish(sku, request.quantity()));
    }

    @PostMapping("/reserve")
    public ApiResponse<StockReservationDto> reserve(@Valid @RequestBody ReserveStockRequest request) {
        return ApiResponse.ok("Stock reserved", repository.reserve(request));
    }

    @PostMapping("/confirm/{reservationId}")
    public ApiResponse<StockReservationDto> confirm(@PathVariable String reservationId) {
        return ApiResponse.ok("Reservation confirmed", repository.confirm(reservationId));
    }

    @PostMapping("/release/{reservationId}")
    public ApiResponse<StockReservationDto> release(@PathVariable String reservationId) {
        return ApiResponse.ok("Stock released", repository.release(reservationId));
    }

    @GetMapping("/reservations/{reservationId}")
    public ApiResponse<StockReservationDto> getReservation(@PathVariable String reservationId) {
        return ApiResponse.ok(repository.getReservation(reservationId));
    }
}
