package com.demo.ecommerce.inventory;

import com.demo.ecommerce.common.dto.InventoryDto;
import com.demo.ecommerce.common.dto.ReserveStockRequest;
import com.demo.ecommerce.common.dto.StockLineItem;
import com.demo.ecommerce.common.dto.StockReservationDto;
import com.demo.ecommerce.common.exception.BusinessRuleException;
import com.demo.ecommerce.common.exception.ResourceNotFoundException;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryInventoryRepository {

    private final Map<String, InventoryDto> stockBySku = new ConcurrentHashMap<>();
    private final Map<String, StockReservationDto> reservationsById = new ConcurrentHashMap<>();

    @PostConstruct
    public void seedInventory() {
        putInitialStock("SKU-LAPTOP-01", 15);
        putInitialStock("SKU-KEYBD-02", 40);
        putInitialStock("SKU-MOUSE-03", 60);
        putInitialStock("SKU-MON-04", 20);
        putInitialStock("SKU-HEAD-05", 35);
    }

    private void putInitialStock(String sku, int available) {
        stockBySku.put(sku, new InventoryDto(sku, available, 0, Instant.now()));
    }

    public List<InventoryDto> findAll() {
        return stockBySku.values().stream()
                .sorted(Comparator.comparing(InventoryDto::sku))
                .toList();
    }

    public InventoryDto findBySku(String sku) {
        InventoryDto item = stockBySku.get(sku);
        if (item == null) {
            throw new ResourceNotFoundException("Inventory record not found for SKU: " + sku);
        }
        return item;
    }

    public synchronized InventoryDto replenish(String sku, int quantity) {
        InventoryDto existing = stockBySku.getOrDefault(
                sku, new InventoryDto(sku, 0, 0, Instant.now()));
        InventoryDto updated = new InventoryDto(
                sku,
                existing.availableQuantity() + quantity,
                existing.reservedQuantity(),
                Instant.now());
        stockBySku.put(sku, updated);
        return updated;
    }

    public synchronized StockReservationDto reserve(ReserveStockRequest request) {
        for (StockLineItem line : request.items()) {
            InventoryDto current = findBySku(line.sku());
            if (current.availableQuantity() < line.quantity()) {
                throw new BusinessRuleException(
                        "Insufficient stock for " + line.sku()
                                + ": requested " + line.quantity()
                                + ", available " + current.availableQuantity());
            }
        }

        Instant now = Instant.now();
        for (StockLineItem line : request.items()) {
            InventoryDto current = stockBySku.get(line.sku());
            stockBySku.put(line.sku(), new InventoryDto(
                    line.sku(),
                    current.availableQuantity() - line.quantity(),
                    current.reservedQuantity() + line.quantity(),
                    now));
        }

        String reservationId = "RES-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        StockReservationDto reservation = new StockReservationDto(
                reservationId,
                request.orderId(),
                "RESERVED",
                List.copyOf(request.items()),
                now);
        reservationsById.put(reservationId, reservation);
        return reservation;
    }

    public synchronized StockReservationDto confirm(String reservationId) {
        StockReservationDto existing = getReservation(reservationId);
        if ("CONFIRMED".equals(existing.status())) {
            return existing;
        }
        if (!"RESERVED".equals(existing.status())) {
            throw new BusinessRuleException("Cannot confirm reservation in status: " + existing.status());
        }

        Instant now = Instant.now();
        for (StockLineItem line : existing.items()) {
            InventoryDto current = stockBySku.get(line.sku());
            stockBySku.put(line.sku(), new InventoryDto(
                    line.sku(),
                    current.availableQuantity(),
                    Math.max(0, current.reservedQuantity() - line.quantity()),
                    now));
        }

        StockReservationDto confirmed = new StockReservationDto(
                existing.reservationId(),
                existing.orderId(),
                "CONFIRMED",
                existing.items(),
                existing.createdAt());
        reservationsById.put(reservationId, confirmed);
        return confirmed;
    }

    public synchronized StockReservationDto release(String reservationId) {
        StockReservationDto existing = getReservation(reservationId);
        if ("RELEASED".equals(existing.status())) {
            return existing;
        }

        Instant now = Instant.now();
        boolean wasReserved = "RESERVED".equals(existing.status());
        for (StockLineItem line : existing.items()) {
            InventoryDto current = stockBySku.get(line.sku());
            int newReserved = wasReserved
                    ? Math.max(0, current.reservedQuantity() - line.quantity())
                    : current.reservedQuantity();
            stockBySku.put(line.sku(), new InventoryDto(
                    line.sku(),
                    current.availableQuantity() + line.quantity(),
                    newReserved,
                    now));
        }

        StockReservationDto released = new StockReservationDto(
                existing.reservationId(),
                existing.orderId(),
                "RELEASED",
                existing.items(),
                existing.createdAt());
        reservationsById.put(reservationId, released);
        return released;
    }

    public StockReservationDto getReservation(String reservationId) {
        StockReservationDto res = reservationsById.get(reservationId);
        if (res == null) {
            throw new ResourceNotFoundException("Reservation not found: " + reservationId);
        }
        return res;
    }
}
