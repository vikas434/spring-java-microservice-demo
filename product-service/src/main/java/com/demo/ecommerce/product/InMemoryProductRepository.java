package com.demo.ecommerce.product;

import com.demo.ecommerce.common.dto.ProductDto;
import com.demo.ecommerce.common.exception.ResourceNotFoundException;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryProductRepository {

    private final Map<String, ProductDto> productMap = new ConcurrentHashMap<>();

    @PostConstruct
    public void seedCatalog() {
        save(new ProductDto("SKU-LAPTOP-01", "ProBook 14 Developer Laptop",
                "14-inch aluminum developer laptop, 32GB RAM, 1TB NVMe", "Electronics",
                new BigDecimal("1299.00"), true));
        save(new ProductDto("SKU-KEYBD-02", "Tactile Mechanical Keyboard",
                "Hot-swappable wireless 75% mechanical keyboard", "Accessories",
                new BigDecimal("119.50"), true));
        save(new ProductDto("SKU-MOUSE-03", "Ergonomic Precision Mouse",
                "Low-latency dual-mode wireless productivity mouse", "Accessories",
                new BigDecimal("69.00"), true));
        save(new ProductDto("SKU-MON-04", "UltraSharp 27 4K USB-C Monitor",
                "27-inch IPS 4K display with 90W USB-C power delivery", "Electronics",
                new BigDecimal("449.00"), true));
        save(new ProductDto("SKU-HEAD-05", "Studio ANC Wireless Headphones",
                "Over-ear active noise-cancelling headphones with multipoint audio", "Audio",
                new BigDecimal("229.00"), true));
    }

    public List<ProductDto> findAll(String category, String query) {
        return productMap.values().stream()
                .filter(p -> category == null || category.isBlank()
                        || p.category().equalsIgnoreCase(category.trim()))
                .filter(p -> query == null || query.isBlank()
                        || matchesQuery(p, query.trim().toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(ProductDto::sku))
                .toList();
    }

    public ProductDto findBySku(String sku) {
        ProductDto product = productMap.get(sku);
        if (product == null) {
            throw new ResourceNotFoundException("Product not found for SKU: " + sku);
        }
        return product;
    }

    public ProductDto save(ProductDto product) {
        productMap.put(product.sku(), product);
        return product;
    }

    public void deleteBySku(String sku) {
        if (productMap.remove(sku) == null) {
            throw new ResourceNotFoundException("Product not found for SKU: " + sku);
        }
    }

    private boolean matchesQuery(ProductDto p, String q) {
        return p.sku().toLowerCase(Locale.ROOT).contains(q)
                || p.name().toLowerCase(Locale.ROOT).contains(q)
                || (p.description() != null && p.description().toLowerCase(Locale.ROOT).contains(q));
    }
}
