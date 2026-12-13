package com.demo.ecommerce.gateway;

import com.demo.ecommerce.common.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class GatewayProxyController {

    public record ServiceRoute(String serviceName, String baseUrl) {}

    private final Map<String, ServiceRoute> routeTable;
    private final RestClient restClient;

    public GatewayProxyController(
            RestClient.Builder builder,
            @Value("${services.product.url:http://localhost:8081}") String productUrl,
            @Value("${services.inventory.url:http://localhost:8082}") String inventoryUrl,
            @Value("${services.customer.url:http://localhost:8083}") String customerUrl,
            @Value("${services.cart.url:http://localhost:8084}") String cartUrl,
            @Value("${services.order.url:http://localhost:8085}") String orderUrl,
            @Value("${services.payment.url:http://localhost:8086}") String paymentUrl,
            @Value("${services.notification.url:http://localhost:8087}") String notificationUrl) {
        this.restClient = builder.build();
        Map<String, ServiceRoute> routes = new LinkedHashMap<>();
        routes.put("products", new ServiceRoute("product-service", productUrl));
        routes.put("inventory", new ServiceRoute("inventory-service", inventoryUrl));
        routes.put("customers", new ServiceRoute("customer-service", customerUrl));
        routes.put("carts", new ServiceRoute("cart-service", cartUrl));
        routes.put("orders", new ServiceRoute("order-service", orderUrl));
        routes.put("payments", new ServiceRoute("payment-service", paymentUrl));
        routes.put("notifications", new ServiceRoute("notification-service", notificationUrl));
        this.routeTable = Collections.unmodifiableMap(routes);
    }

    @GetMapping("/api/gateway/health")
    public ApiResponse<Map<String, Object>> clusterHealth() {
        Map<String, Object> services = new LinkedHashMap<>();
        boolean allUp = true;
        for (Map.Entry<String, ServiceRoute> entry : routeTable.entrySet()) {
            ServiceRoute route = entry.getValue();
            String status = checkActuatorHealth(route.baseUrl());
            if (!"UP".equals(status)) {
                allUp = false;
            }
            Map<String, String> detail = new LinkedHashMap<>();
            detail.put("service", route.serviceName());
            detail.put("routePrefix", "/api/" + entry.getKey());
            detail.put("baseUrl", route.baseUrl());
            detail.put("status", status);
            services.put(route.serviceName(), detail);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("gateway", "UP");
        summary.put("allServicesHealthy", allUp);
        summary.put("services", services);
        return ApiResponse.ok(summary);
    }

    @RequestMapping(value = {
            "/api/products", "/api/products/**",
            "/api/inventory", "/api/inventory/**",
            "/api/customers", "/api/customers/**",
            "/api/carts", "/api/carts/**",
            "/api/orders", "/api/orders/**",
            "/api/payments", "/api/payments/**",
            "/api/notifications", "/api/notifications/**"
    })
    public ResponseEntity<?> proxyRequest(
            HttpServletRequest servletRequest,
            @RequestBody(required = false) byte[] body) {

        String path = servletRequest.getRequestURI();
        String[] segments = path.split("/");
        String routeKey = segments.length > 2 ? segments[2] : "";
        ServiceRoute target = routeTable.get(routeKey);
        if (target == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.error("No route registered for path: " + path));
        }

        String query = servletRequest.getQueryString();
        String fullUrl = target.baseUrl() + path + (query != null && !query.isBlank() ? "?" + query : "");
        HttpMethod method = HttpMethod.valueOf(servletRequest.getMethod());

        try {
            RestClient.RequestBodySpec spec = restClient.method(method)
                    .uri(URI.create(fullUrl));

            String contentType = servletRequest.getContentType();
            if (contentType != null && !contentType.isBlank()) {
                spec.contentType(MediaType.parseMediaType(contentType));
            }
            if (body != null && body.length > 0) {
                spec.body(body);
            }

            ResponseEntity<byte[]> upstream = spec.retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {
                        // Pass upstream 4xx/5xx statuses and JSON payloads straight back to caller
                    })
                    .toEntity(byte[].class);

            HttpHeaders outHeaders = new HttpHeaders();
            MediaType upstreamType = upstream.getHeaders().getContentType();
            outHeaders.setContentType(upstreamType != null ? upstreamType : MediaType.APPLICATION_JSON);
            outHeaders.add("X-Routed-Service", target.serviceName());

            return new ResponseEntity<>(upstream.getBody(), outHeaders, upstream.getStatusCode());
        } catch (RestClientException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.error("Downstream microservice '" + target.serviceName()
                            + "' is unreachable at " + target.baseUrl()));
        }
    }

    private String checkActuatorHealth(String baseUrl) {
        try {
            ResponseEntity<String> res = restClient.get()
                    .uri(baseUrl + "/actuator/health")
                    .retrieve()
                    .toEntity(String.class);
            return res.getStatusCode().is2xxSuccessful() ? "UP" : "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }
}
