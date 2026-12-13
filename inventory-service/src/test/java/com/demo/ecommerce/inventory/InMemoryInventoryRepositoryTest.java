package com.demo.ecommerce.inventory;

import com.demo.ecommerce.common.dto.InventoryDto;
import com.demo.ecommerce.common.dto.ReserveStockRequest;
import com.demo.ecommerce.common.dto.StockLineItem;
import com.demo.ecommerce.common.dto.StockReservationDto;
import com.demo.ecommerce.common.exception.BusinessRuleException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryInventoryRepositoryTest {

    private InMemoryInventoryRepository repository;

    @BeforeEach
    void setUp() {
        repository = new InMemoryInventoryRepository();
        repository.seedInventory();
    }

    @Test
    void reserveConfirmAndReleaseUpdatesHashMapAtomically() {
        StockReservationDto res = repository.reserve(new ReserveStockRequest(
                "ORD-TEST-1", List.of(new StockLineItem("SKU-LAPTOP-01", 3))));

        InventoryDto afterReserve = repository.findBySku("SKU-LAPTOP-01");
        assertThat(afterReserve.availableQuantity()).isEqualTo(12);
        assertThat(afterReserve.reservedQuantity()).isEqualTo(3);

        repository.confirm(res.reservationId());
        InventoryDto afterConfirm = repository.findBySku("SKU-LAPTOP-01");
        assertThat(afterConfirm.availableQuantity()).isEqualTo(12);
        assertThat(afterConfirm.reservedQuantity()).isZero();

        repository.release(res.reservationId());
        InventoryDto afterCancelRelease = repository.findBySku("SKU-LAPTOP-01");
        assertThat(afterCancelRelease.availableQuantity()).isEqualTo(15);
        assertThat(afterCancelRelease.reservedQuantity()).isZero();
    }

    @Test
    void reserveRejectsWhenRequestedExceedsAvailable() {
        assertThatThrownBy(() -> repository.reserve(new ReserveStockRequest(
                "ORD-TEST-2", List.of(new StockLineItem("SKU-LAPTOP-01", 999)))))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Insufficient stock");
    }
}
