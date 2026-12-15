# Spring Java Microservice Demo

[![Java CI with Maven](https://github.com/vikas434/spring-java-microservice-demo/actions/workflows/ci.yml/badge.svg)](https://github.com/vikas434/spring-java-microservice-demo/actions/workflows/ci.yml)
![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 3.4.1](https://img.shields.io/badge/Spring%20Boot-3.4.1-6DB33F?logo=springboot&logoColor=white)
![Architecture](https://img.shields.io/badge/Architecture-Microservices%20Monorepo-0284C7)
![Storage](https://img.shields.io/badge/Storage-In--Memory%20ConcurrentHashMap-7C3AED)

An end-to-end **E-Commerce Microservices Reference Architecture** built with **Java 17** and **Spring Boot 3.4**, organized in a single multi-module Maven monorepo and engineered to run **100% locally with zero external infrastructure**.

Most microservice demos require gigabytes of Docker containers (MySQL, MongoDB, Redis, Kafka, Keycloak, Eureka) before you can trace a single request. This repository takes a different approach: **every microservice runs as its own standalone Spring Boot process with its own isolated, thread-safe in-memory `ConcurrentHashMap` data store**, communicating strictly over HTTP REST APIs through a unified **API Gateway** and **Order Checkout Saga Orchestrator**.

> **Capstone:** the course capstone brief (coupon codes at checkout) and its verifier are in [CAPSTONE.md](CAPSTONE.md).

---

## Table of Contents

1. [System Architecture](#1-system-architecture)
2. [How It Works Under the Hood](#2-how-it-works-under-the-hood)
   - [Database-per-Service via Isolated In-Memory Maps](#21-database-per-service-via-isolated-in-memory-maps)
   - [API Gateway & Reverse-Proxy Routing](#22-api-gateway--reverse-proxy-routing-api-gateway-8080)
   - [Two-Phase Atomic Stock Reservation](#23-two-phase-atomic-stock-reservation-inventory-service-8082)
   - [Checkout Saga Orchestration & Compensating Rollback](#24-checkout-saga-orchestration--compensating-rollback-order-service-8085)
   - [Idempotent Payments & Refund State Machine](#25-idempotent-payments--refund-state-machine-payment-service-8086)
   - [In-Process 8-Service E2E Test Harness](#26-in-process-8-service-e2e-test-harness-e2e-tests)
3. [Monorepo Module Layout](#3-monorepo-module-layout)
4. [Pre-Seeded Demo Data](#4-pre-seeded-demo-data)
5. [Quick Start (Run Locally in 30 Seconds)](#5-quick-start-run-locally-in-30-seconds)
6. [Hands-On API Walkthrough (`curl` Cookbook)](#6-hands-on-api-walkthrough-curl-cookbook)
7. [API Endpoint Reference](#7-api-endpoint-reference)
8. [Configuration & Environment Variables](#8-configuration--environment-variables)
9. [Mapping to Production Infrastructure](#9-mapping-to-production-infrastructure)

---

## 1. System Architecture

The platform consists of **8 independent Spring Boot applications** (`api-gateway` + 7 domain microservices) plus a shared contract library (`common-lib`) and an integration test harness (`e2e-tests`).

```mermaid
flowchart TD
    subgraph Clients["Entry Points"]
        UI["Interactive Web Playground<br/>(http://localhost:8080)"]
        CLI["CLI / REST Client / curl"]
    end

    UI --> GW
    CLI --> GW

    GW["api-gateway (:8080)<br/>Reverse Proxy + Health Aggregator"]

    GW -- "/api/products/**" --> PS["product-service (:8081)<br/>Store: ConcurrentHashMap&lt;Sku, ProductDto&gt;"]
    GW -- "/api/inventory/**" --> IS["inventory-service (:8082)<br/>Store: ConcurrentHashMap&lt;Sku, InventoryDto&gt;<br/>+ ConcurrentHashMap&lt;ResId, Reservation&gt;"]
    GW -- "/api/customers/**" --> CS["customer-service (:8083)<br/>Store: ConcurrentHashMap&lt;Id, CustomerDto&gt;"]
    GW -- "/api/carts/**" --> CTS["cart-service (:8084)<br/>Store: ConcurrentHashMap&lt;CustomerId, Map&lt;Sku, Item&gt;&gt;"]
    GW -- "/api/orders/**" --> OS["order-service (:8085)<br/>Saga Orchestrator<br/>Store: ConcurrentHashMap&lt;OrderId, OrderDto&gt;"]
    GW -- "/api/payments/**" --> PMS["payment-service (:8086)<br/>Store: ConcurrentHashMap&lt;PayId, PaymentDto&gt;"]
    GW -- "/api/notifications/**" --> NS["notification-service (:8087)<br/>Store: ConcurrentHashMap&lt;Id, NotificationDto&gt;"]

    CTS -. "GET /api/products/{sku}<br/>(Live price & active check)" .-> PS
    OS -. "1. GET /api/carts/{customerId}" .-> CTS
    OS -. "2. GET /api/customers/{id}" .-> CS
    OS -. "3. GET /api/products/{sku}" .-> PS
    OS -. "4. POST /api/inventory/reserve | confirm | release" .-> IS
    OS -. "5. POST /api/payments | refund" .-> PMS
    OS -. "6. POST /api/notifications" .-> NS
```

---

## 2. How It Works Under the Hood

### 2.1 Database-per-Service via Isolated In-Memory Maps

Even though every module lives in a single Git repository (monorepo), **services never share memory or Java references at runtime**:

- Each microservice boots in its own JVM process on a dedicated port (`8081`–`8087`) and owns its private `ConcurrentHashMap`.
- Cross-domain reads and mutations happen **exclusively over HTTP JSON contracts** defined as immutable Java 17 `record`s in `common-lib` wrapped in a standard envelope:
  ```json
  {
    "success": true,
    "message": "OK",
    "data": { ... },
    "timestamp": "2026-12-13T05:17:10.829419Z"
  }
  ```
- Every service imports a shared `GlobalExceptionHandler` (`@RestControllerAdvice`) that translates domain exceptions into consistent HTTP statuses:
  - `ResourceNotFoundException` &rarr; `404 Not Found`
  - `BusinessRuleException` (e.g., insufficient stock, inactive SKU, empty cart) &rarr; `409 Conflict`
  - `MethodArgumentNotValidException` &rarr; `400 Bad Request`
  - `UpstreamServiceException` (downstream HTTP error/timeout) &rarr; `502 Bad Gateway`

---

### 2.2 API Gateway & Reverse-Proxy Routing (`api-gateway :8080`)

`GatewayProxyController` acts as the single unified ingress for external callers:

1. **Path-Prefix Routing**: Inspects `/api/{routeKey}/**` against an immutable in-memory route table (`products`, `inventory`, `customers`, `carts`, `orders`, `payments`, `notifications`) and forwards the HTTP method, query parameters, headers, and raw byte payload via Spring 6's `RestClient`.
2. **Transparent Status & Payload Forwarding**: Preserves downstream HTTP status codes (`200`, `201`, `404`, `409`, `422`) and JSON error bodies verbatim, attaching an `X-Routed-Service` response header (e.g., `X-Routed-Service: order-service`) for observability. If a target microservice is offline, the gateway returns `503 Service Unavailable`.
3. **Cluster Health Aggregation (`GET /api/gateway/health`)**: Polls `/actuator/health` on all 7 backend microservices and returns a consolidated readiness snapshot (`allServicesHealthy: true/false`).
4. **Built-in Storefront Playground (`GET /`)**: Serves a zero-dependency interactive web dashboard (`static/index.html`) to inspect live service health, browse catalog stock, add items to cart, trigger both successful checkouts and declined-payment Saga rollbacks, and cancel orders.

---

### 2.3 Two-Phase Atomic Stock Reservation (`inventory-service :8082`)

Directly subtracting stock before payment completes leads to lost inventory on payment failures; subtracting stock *after* payment risks overselling. `InMemoryInventoryRepository` solves this with a thread-safe (`synchronized`) **two-phase reservation model** over two maps (`stockBySku` and `reservationsById`):

```mermaid
stateDiagram-v2
    [*] --> RESERVED : POST /api/inventory/reserve<br/>(available -= qty, reserved += qty)
    RESERVED --> CONFIRMED : POST /api/inventory/confirm/{id}<br/>(reserved -= qty, stock permanently sold)
    RESERVED --> RELEASED : POST /api/inventory/release/{id}<br/>(Saga Rollback: available += qty, reserved -= qty)
    CONFIRMED --> RELEASED : POST /api/inventory/release/{id}<br/>(Order Cancelled: available += qty restored)
```

- **All-or-Nothing Batch Check**: When an order contains multiple SKUs, `reserve()` validates available quantity across *every* line item first. If any single SKU lacks stock, `409 Conflict` is thrown and **no SKU is mutated**.
- **Idempotent Transitions**: Calling `confirm` or `release` multiple times on the same `reservationId` safely returns the current state without double-counting stock.

---

### 2.4 Checkout Saga Orchestration & Compensating Rollback (`order-service :8085`)

`OrderOrchestrationService` implements the **Orchestration-based Saga Pattern** for distributed order placement (`POST /api/orders` and `POST /api/orders/checkout/{customerId}`).

#### Happy-Path Checkout vs. Payment Failure Compensating Rollback

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant GW as api-gateway (:8080)
    participant OS as order-service (:8085)
    participant CTS as cart-service (:8084)
    participant CS as customer-service (:8083)
    participant PS as product-service (:8081)
    participant IS as inventory-service (:8082)
    participant PM as payment-service (:8086)
    participant NS as notification-service (:8087)

    Client->>GW: POST /api/orders/checkout/CUST-1001
    GW->>OS: Forward checkout request
    OS->>CTS: GET /api/carts/CUST-1001
    CTS-->>OS: Cart items & quantities
    OS->>CS: GET /api/customers/CUST-1001
    CS-->>OS: Customer profile & shipping address
    OS->>PS: GET /api/products/{sku} (for each item)
    PS-->>OS: Authoritative catalog price & active status
    OS->>IS: POST /api/inventory/reserve
    IS-->>OS: Reservation (status = RESERVED)
    OS->>PM: POST /api/payments

    alt Payment Approved (e.g., CREDIT_CARD / UPI)
        PM-->>OS: Payment (status = COMPLETED)
        OS->>IS: POST /api/inventory/confirm/{reservationId}
        OS->>CTS: DELETE /api/carts/CUST-1001 (clear cart)
        OS->>NS: POST /api/notifications (ORDER_CONFIRMED)
        OS-->>GW: 201 Created (Order status = CONFIRMED)
        GW-->>Client: 201 Created
    else Payment Declined (e.g., DECLINED_CARD)
        PM-->>OS: Payment (status = FAILED)
        Note over OS,IS: Compensating Saga Transaction
        OS->>IS: POST /api/inventory/release/{reservationId}
        IS-->>OS: Reserved stock restored to availableQuantity
        Note over OS,CTS: Cart intentionally kept intact for retry
        OS->>NS: POST /api/notifications (PAYMENT_FAILED)
        OS-->>GW: 422 Unprocessable Entity (Order status = PAYMENT_FAILED)
        GW-->>Client: 422 Unprocessable Entity
    end
```

#### Post-Checkout Order Cancellation (`POST /api/orders/{orderId}/cancel`)
Cancelling a `CONFIRMED` order runs a reverse saga across three downstream services:
1. Refunds the charge via `POST /api/payments/{paymentId}/refund` (`COMPLETED` &rarr; `REFUNDED`).
2. Restores sold units back to `availableQuantity` via `POST /api/inventory/release/{reservationId}` (`CONFIRMED` &rarr; `RELEASED`).
3. Marks the order `CANCELLED` and emits an `ORDER_CANCELLED` notification to `notification-service`.

---

### 2.5 Idempotent Payments & Refund State Machine (`payment-service :8086`)

`InMemoryPaymentRepository` maintains both `paymentsById` and a secondary index `paymentIdByOrderId`:
- **Idempotency by `orderId`**: Duplicate payment requests for the same `orderId` return the existing `PaymentDto` instead of charging the customer twice.
- **Deterministic Failure Simulation**: Passing `"paymentMethod": "DECLINED_CARD"` deterministically produces a `FAILED` payment (`DECLINED-CARD-AUTH`) so developers and automated tests can trigger Saga rollbacks on demand. Any other method (`CREDIT_CARD`, `UPI`, `WALLET`) succeeds with a generated transaction reference.

---

### 2.6 In-Process 8-Service E2E Test Harness (`e2e-tests`)

In Root `pom.xml`, `spring-boot-maven-plugin` is configured with `<classifier>exec</classifier>`:
- `target/<service>-1.0.0.jar` remains a standard library JAR importable on the test classpath.
- `target/<service>-1.0.0-exec.jar` is the standalone executable fat JAR launched by `scripts/start-all.sh`.

This enables `EcommerceMicroservicesE2ETest` (in `e2e-tests`) to boot **all 8 real Spring Boot `ApplicationContext`s** simultaneously on random ephemeral ports (`--server.port=0`, `--spring.jmx.enabled=false`), dynamically wire their live URLs into `cart-service`, `order-service`, and `api-gateway`, and verify the complete distributed lifecycle in **~3 seconds** during `mvn test` and GitHub Actions CI.

---

## 3. Monorepo Module Layout

```text
spring-java-microservice-demo/
├── pom.xml                        # Parent aggregator POM (Spring Boot 3.4.1, Java 17)
├── common-lib/                    # Shared DTO records, ApiResponse<T>, GlobalExceptionHandler
├── api-gateway/                   # (:8080) Reverse proxy router, health aggregator & Web UI
├── product-service/               # (:8081) Product catalog CRUD, category filter & search
├── inventory-service/             # (:8082) Two-phase stock reservation, confirmation & release
├── customer-service/              # (:8083) Customer profiles, shipping addresses & tiers
├── cart-service/                  # (:8084) Per-customer shopping cart with live price lookup
├── order-service/                 # (:8085) Checkout Saga orchestrator, rollback & cancellation
├── payment-service/               # (:8086) Idempotent payment charging & refunds
├── notification-service/          # (:8087) In-memory event & email notification audit log
├── e2e-tests/                     # JUnit 5 multi-service integration test suite
├── scripts/
│   ├── start-all.sh               # Launches all 8 executable JARs & polls gateway readiness
│   ├── demo-flow.sh               # Automated curl walkthrough of happy path & Saga rollback
│   └── stop-all.sh                # Gracefully terminates all local microservice PIDs
└── .github/workflows/ci.yml       # GitHub Actions pipeline running unit + 8-service E2E tests
```

---

## 4. Pre-Seeded Demo Data

On startup (`@PostConstruct`), `product-service`, `inventory-service`, and `customer-service` populate their `ConcurrentHashMap` stores with ready-to-use records:

### Seeded Catalog & Warehouse Stock

| SKU | Product Name | Category | Unit Price | Initial Stock |
| :--- | :--- | :--- | :---: | :---: |
| `SKU-LAPTOP-01` | ProBook 14 Developer Laptop | `Electronics` | `$1299.00` | `15` |
| `SKU-KEYBD-02` | Tactile Mechanical Keyboard | `Accessories` | `$119.50` | `40` |
| `SKU-MOUSE-03` | Ergonomic Precision Mouse | `Accessories` | `$69.00` | `60` |
| `SKU-MON-04` | UltraSharp 27 4K USB-C Monitor | `Electronics` | `$449.00` | `20` |
| `SKU-HEAD-05` | Studio ANC Wireless Headphones | `Audio` | `$229.00` | `35` |

### Seeded Customers

| Customer ID | Name | Email | Tier | Shipping Address |
| :--- | :--- | :--- | :---: | :--- |
| `CUST-1001` | Aarav Sharma | `aarav.sharma@example.com` | `GOLD` | 42 Residency Road, Bengaluru 560025 |
| `CUST-1002` | Maya Nair | `maya.nair@example.com` | `PLATINUM` | 18 Marine Drive, Mumbai 400020 |

> **Note:** Because all storage lives in JVM memory (`ConcurrentHashMap`), restarting the services resets catalog, inventory, carts, orders, payments, and notifications cleanly back to this baseline.

---

## 5. Quick Start (Run Locally in 30 Seconds)

### Prerequisites
- **JDK 17+** (`java -version`)
- **Apache Maven 3.8+** (`mvn -version`)

### Step 1 — Build All Modules & Run Automated E2E Tests
```bash
git clone https://github.com/vikas434/spring-java-microservice-demo.git
cd spring-java-microservice-demo
mvn clean package
```

### Step 2 — Start All 8 Microservices Locally
```bash
./scripts/start-all.sh
```
This launches all 8 `-exec.jar` processes (`-Xmx256m` each, logs written to `logs/<service>.log`, PIDs tracked in `.pids/`) and waits until `http://localhost:8080/api/gateway/health` confirms `allServicesHealthy: true`.

### Step 3 — Explore via Browser UI or Automated CLI Demo
- **Browser Playground**: Open [http://localhost:8080](http://localhost:8080)
- **CLI Walkthrough**:
  ```bash
  ./scripts/demo-flow.sh
  ```

### Step 4 — Stop All Services
```bash
./scripts/stop-all.sh
```

---

## 6. Hands-On API Walkthrough (`curl` Cookbook)

Once `./scripts/start-all.sh` is running, every microservice is reachable through `http://localhost:8080`:

### 1. Check Aggregated Mesh Health
```bash
curl -s http://localhost:8080/api/gateway/health | python3 -m json.tool
```

### 2. Filter Product Catalog & Check Stock
```bash
curl -s "http://localhost:8080/api/products?category=Accessories" | python3 -m json.tool
curl -s http://localhost:8080/api/inventory/SKU-KEYBD-02 | python3 -m json.tool
```

### 3. Add Items to Customer Cart (`cart-service` &rarr; `product-service`)
```bash
curl -s -X POST http://localhost:8080/api/carts/CUST-1001/items \
  -H "Content-Type: application/json" \
  -d '{"sku": "SKU-KEYBD-02", "quantity": 2}' | python3 -m json.tool
```

### 4. Simulate Payment Failure & Observe Saga Stock Rollback
```bash
curl -s -X POST http://localhost:8080/api/orders/checkout/CUST-1001 \
  -H "Content-Type: application/json" \
  -d '{"paymentMethod": "DECLINED_CARD"}' | python3 -m json.tool

# Verify SKU-KEYBD-02 stock rolled back to 40 (reservedQuantity = 0)
curl -s http://localhost:8080/api/inventory/SKU-KEYBD-02 | python3 -m json.tool
```

### 5. Complete Checkout with a Valid Card
```bash
curl -s -X POST http://localhost:8080/api/orders/checkout/CUST-1001 \
  -H "Content-Type: application/json" \
  -d '{"paymentMethod": "CREDIT_CARD"}' | python3 -m json.tool

# Verify SKU-KEYBD-02 stock is now 38 and cart is cleared
curl -s http://localhost:8080/api/inventory/SKU-KEYBD-02 | python3 -m json.tool
curl -s http://localhost:8080/api/carts/CUST-1001 | python3 -m json.tool
```

### 6. Cancel Confirmed Order (Refund Payment + Restore Stock)
```bash
# Replace ORD-XXXXXXXX with the confirmed order id from step 5
curl -s -X POST http://localhost:8080/api/orders/ORD-XXXXXXXX/cancel | python3 -m json.tool
```

### 7. Inspect Dispatched Customer Notifications
```bash
curl -s "http://localhost:8080/api/notifications?customerId=CUST-1001" | python3 -m json.tool
```

---

## 7. API Endpoint Reference

| Microservice | Direct Port | Gateway Route | Method | Description |
| :--- | :---: | :--- | :---: | :--- |
| `api-gateway` | `8080` | `/api/gateway/health` | `GET` | Aggregated health across all 7 backend services |
| `product-service` | `8081` | `/api/products` | `GET` | List products (optional `?category=` and `?q=`) |
| `product-service` | `8081` | `/api/products/{sku}` | `GET` | Fetch product details by SKU |
| `product-service` | `8081` | `/api/products` | `POST` | Create or update a product in the catalog |
| `product-service` | `8081` | `/api/products/{sku}` | `DELETE` | Delete a product by SKU |
| `inventory-service` | `8082` | `/api/inventory` | `GET` | List stock levels across all SKUs |
| `inventory-service` | `8082` | `/api/inventory/{sku}` | `GET` | Inspect available & reserved stock for a SKU |
| `inventory-service` | `8082` | `/api/inventory/{sku}/replenish` | `POST` | Add stock units (`{"quantity": 10}`) |
| `inventory-service` | `8082` | `/api/inventory/reserve` | `POST` | Atomically reserve stock for an order |
| `inventory-service` | `8082` | `/api/inventory/confirm/{resId}` | `POST` | Finalize reservation after payment succeeds |
| `inventory-service` | `8082` | `/api/inventory/release/{resId}` | `POST` | Release/restore stock on rollback or cancellation |
| `customer-service` | `8083` | `/api/customers` | `GET` | List all customers |
| `customer-service` | `8083` | `/api/customers/{id}` | `GET` | Get customer profile by ID |
| `customer-service` | `8083` | `/api/customers` | `POST` | Register or update a customer |
| `cart-service` | `8084` | `/api/carts/{customerId}` | `GET` | View shopping cart & calculated subtotals |
| `cart-service` | `8084` | `/api/carts/{customerId}/items` | `POST` | Add SKU & quantity to cart |
| `cart-service` | `8084` | `/api/carts/{customerId}/items/{sku}` | `DELETE` | Remove a specific SKU from cart |
| `cart-service` | `8084` | `/api/carts/{customerId}` | `DELETE` | Empty customer cart |
| `order-service` | `8085` | `/api/orders` | `GET` | List orders (optional `?customerId=`) |
| `order-service` | `8085` | `/api/orders/{orderId}` | `GET` | Fetch order details & Saga status |
| `order-service` | `8085` | `/api/orders` | `POST` | Place a direct order (bypasses cart) |
| `order-service` | `8085` | `/api/orders/checkout/{customerId}` | `POST` | Checkout customer's active cart |
| `order-service` | `8085` | `/api/orders/{orderId}/cancel` | `POST` | Cancel order, refund payment & restore stock |
| `payment-service` | `8086` | `/api/payments` | `GET` | List processed payments |
| `payment-service` | `8086` | `/api/payments/{id}` | `GET` | Fetch payment by ID |
| `payment-service` | `8086` | `/api/payments/order/{orderId}` | `GET` | Fetch payment associated with an order |
| `payment-service` | `8086` | `/api/payments` | `POST` | Process an idempotent order payment |
| `payment-service` | `8086` | `/api/payments/{id}/refund` | `POST` | Refund a completed payment |
| `notification-service` | `8087` | `/api/notifications` | `GET` | Query notifications (`?customerId=&orderId=`) |
| `notification-service` | `8087` | `/api/notifications` | `POST` | Record & dispatch an event notification |

---

## 8. Configuration & Environment Variables

Every port and service URL has sensible localhost defaults so zero configuration is needed out of the box, while remaining overridable via environment variables:

| Environment Variable | Default Value | Used By |
| :--- | :--- | :--- |
| `API_GATEWAY_PORT` | `8080` | `api-gateway` |
| `PRODUCT_SERVICE_PORT` / `PRODUCT_SERVICE_URL` | `8081` / `http://localhost:8081` | `product-service`, `cart-service`, `order-service`, `api-gateway` |
| `INVENTORY_SERVICE_PORT` / `INVENTORY_SERVICE_URL` | `8082` / `http://localhost:8082` | `inventory-service`, `order-service`, `api-gateway` |
| `CUSTOMER_SERVICE_PORT` / `CUSTOMER_SERVICE_URL` | `8083` / `http://localhost:8083` | `customer-service`, `order-service`, `api-gateway` |
| `CART_SERVICE_PORT` / `CART_SERVICE_URL` | `8084` / `http://localhost:8084` | `cart-service`, `order-service`, `api-gateway` |
| `ORDER_SERVICE_PORT` / `ORDER_SERVICE_URL` | `8085` / `http://localhost:8085` | `order-service`, `api-gateway` |
| `PAYMENT_SERVICE_PORT` / `PAYMENT_SERVICE_URL` | `8086` / `http://localhost:8086` | `payment-service`, `order-service`, `api-gateway` |
| `NOTIFICATION_SERVICE_PORT` / `NOTIFICATION_SERVICE_URL` | `8087` / `http://localhost:8087` | `notification-service`, `order-service`, `api-gateway` |

---

## 9. Mapping to Production Infrastructure

This demo intentionally isolates **distributed domain boundaries and Saga control flow** from infrastructure plumbing. To evolve any module toward production deployment, each internal mechanism maps 1-to-1 to standard Spring ecosystem components:

| Demo Component | Local In-Memory Implementation | Production Equivalent |
| :--- | :--- | :--- |
| **Domain Persistence** | `ConcurrentHashMap<Id, Dto>` repositories | Spring Data JPA (PostgreSQL) / MongoDB per service |
| **Cart State** | `ConcurrentHashMap<CustomerId, Map<Sku, Item>>` | Spring Data Redis with TTL expiration |
| **API Gateway** | Spring MVC + `RestClient` proxy controller | Spring Cloud Gateway / Envoy / Kong |
| **Service Discovery** | Configurable `*_SERVICE_URL` properties | Kubernetes DNS / Spring Cloud Netflix Eureka |
| **Resiliency** | `RestClient` error translation (`502` / `503`) | Resilience4j Circuit Breaker, Retry & TimeLimiter |
| **Event Notifications** | Synchronous REST `POST /api/notifications` | Transactional Outbox + Apache Kafka / RabbitMQ |
| **Distributed Tracing** | `X-Routed-Service` header & structured SLF4J logs | Micrometer Tracing + OpenTelemetry + Zipkin/Tempo |
