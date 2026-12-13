# Spring Java Microservice Demo

A complete **E-Commerce Microservices Monorepo** built with **Java 17** and **Spring Boot 3.4**, inspired by [`ecommerce-microservices`](https://github.com/topics/ecommerce-microservices) architectures and designed to run **100% locally with zero external infrastructure** — every microservice maintains its own bounded-context in-memory `HashMap` / `ConcurrentHashMap` data store.

- **Zero Docker / DB / Broker Setup**: No MySQL, PostgreSQL, MongoDB, Redis, or Kafka required. Pre-seeded `ConcurrentHashMap` repositories boot in ~2 seconds.
- **Monolithic Multi-Module Repo (Monorepo)**: All 8 runnable Spring Boot microservices, shared DTO library, end-to-end multi-service test suite, and local runner scripts live in a single repository.
- **Distributed E-Commerce Patterns Included**:
  - **API Gateway & Interactive Storefront UI** (`:8080`) with reverse-proxy routing and live cluster health aggregation (`/api/gateway/health`).
  - **Saga Orchestration with Compensating Rollback** in `order-service`: validates customer, checks catalog pricing, reserves inventory, processes payment, rolls back reserved stock automatically when payment declines (`DECLINED_CARD`), and handles post-checkout order cancellation + payment refund + stock restoration.

---

## Architecture

```mermaid
flowchart TD
    Client["Browser UI / CLI / REST Client"] --> GW["api-gateway (:8080)"]

    GW --> PS["product-service (:8081)<br/>ConcurrentHashMap&lt;Sku, Product&gt;"]
    GW --> IS["inventory-service (:8082)<br/>ConcurrentHashMap&lt;Sku, Inventory&gt;"]
    GW --> CS["customer-service (:8083)<br/>ConcurrentHashMap&lt;Id, Customer&gt;"]
    GW --> CTS["cart-service (:8084)<br/>ConcurrentHashMap&lt;CustomerId, Cart&gt;"]
    GW --> OS["order-service (:8085)<br/>ConcurrentHashMap&lt;Id, Order&gt;"]
    GW --> PMS["payment-service (:8086)<br/>ConcurrentHashMap&lt;Id, Payment&gt;"]
    GW --> NS["notification-service (:8087)<br/>ConcurrentHashMap&lt;Id, Notification&gt;"]

    CTS -. "Live SKU & price lookup" .-> PS
    OS -. "1. Validate customer" .-> CS
    OS -. "2. Fetch catalog pricing" .-> PS
    OS -. "3. Reserve / confirm / release stock" .-> IS
    OS -. "4. Charge / refund payment" .-> PMS
    OS -. "5. Read & clear cart" .-> CTS
    OS -. "6. Dispatch event notification" .-> NS
```

---

## Repository Structure

```text
spring-java-microservice-demo/
├── pom.xml                    # Parent Maven multi-module aggregator (Spring Boot 3.4.1, Java 17)
├── common-lib/                # Shared DTO records, ApiResponse<T>, GlobalExceptionHandler
├── api-gateway/               # (:8080) HTTP reverse proxy, cluster health endpoint & interactive Web UI
├── product-service/           # (:8081) Product catalog CRUD, category filter & keyword search
├── inventory-service/         # (:8082) Atomic stock reservation, confirmation & compensating release
├── customer-service/          # (:8083) Pre-seeded customer profiles & membership tiers
├── cart-service/              # (:8084) Per-customer shopping carts with live product-service validation
├── order-service/             # (:8085) Checkout Saga orchestrator, rollback & order cancellation
├── payment-service/           # (:8086) Idempotent payment processor & refunds (supports DECLINED_CARD)
├── notification-service/      # (:8087) Dispatched order & payment notification history
├── e2e-tests/                 # JUnit 5 suite booting all 8 microservices on ephemeral ports
└── scripts/
    ├── start-all.sh           # Builds & starts all 8 services locally in the background
    ├── demo-flow.sh           # Runs a live end-to-end curl walkthrough through api-gateway
    └── stop-all.sh            # Cleanly stops all local microservice processes
```

---

## Prerequisites

- **Java 17+** (`java -version`)
- **Apache Maven 3.8+** (`mvn -version`)

---

## Quick Start (Run Everything Locally)

### 1. Build & Run Full Unit + 8-Service E2E Test Suite

```bash
mvn clean package
```

### 2. Launch All 8 Microservices Locally

```bash
./scripts/start-all.sh
```

Once started:
- **Interactive Browser Playground**: [http://localhost:8080](http://localhost:8080)
- **Aggregated Cluster Health**: [http://localhost:8080/api/gateway/health](http://localhost:8080/api/gateway/health)

### 3. Run the Automated CLI E2E Walkthrough

```bash
./scripts/demo-flow.sh
```

This script exercises the full e-commerce lifecycle against `http://localhost:8080`:
1. Verifies all 8 microservices report `UP`.
2. Lists the seeded in-memory product catalog and initial `SKU-KEYBD-02` stock (`40`).
3. Adds `2x SKU-KEYBD-02` to `CUST-1001`'s shopping cart.
4. Attempts checkout with `DECLINED_CARD` and verifies **Saga compensating rollback** leaves stock untouched at `40`.
5. Completes checkout with `CREDIT_CARD` and verifies order `CONFIRMED`, stock deducted to `38`, cart cleared, and notifications recorded.

### 4. Stop All Local Services

```bash
./scripts/stop-all.sh
```

---

## API Reference (via API Gateway `:8080`)

| Service | Port | Gateway Endpoint | Description |
| :--- | :---: | :--- | :--- |
| `api-gateway` | `8080` | `GET /api/gateway/health` | Live health status across all microservices |
| `product-service` | `8081` | `GET /api/products?category=&q=` | List/filter products from in-memory catalog |
| `product-service` | `8081` | `POST /api/products` | Create or update a product SKU |
| `inventory-service` | `8082` | `GET /api/inventory/{sku}` | Inspect available & reserved stock for a SKU |
| `inventory-service` | `8082` | `POST /api/inventory/{sku}/replenish` | Add stock quantity (`{"quantity": 10}`) |
| `customer-service` | `8083` | `GET /api/customers` | List pre-seeded customers (`CUST-1001`, `CUST-1002`) |
| `cart-service` | `8084` | `POST /api/carts/{customerId}/items` | Add SKU & quantity (`{"sku":"SKU-KEYBD-02","quantity":2}`) |
| `cart-service` | `8084` | `GET /api/carts/{customerId}` | View customer cart & calculated subtotals |
| `order-service` | `8085` | `POST /api/orders/checkout/{customerId}` | Checkout customer cart (`{"paymentMethod":"CREDIT_CARD"}`) |
| `order-service` | `8085` | `POST /api/orders` | Direct order placement without cart |
| `order-service` | `8085` | `POST /api/orders/{orderId}/cancel` | Cancel confirmed order, refund payment & restore stock |
| `payment-service` | `8086` | `GET /api/payments/order/{orderId}` | Inspect payment record for an order |
| `notification-service` | `8087` | `GET /api/notifications?customerId=` | Inspect dispatched notifications |

### Running Individual Microservices Directly

You can also start any microservice individually in its own terminal:

```bash
mvn -pl product-service spring-boot:run
mvn -pl inventory-service spring-boot:run
mvn -pl customer-service spring-boot:run
mvn -pl payment-service spring-boot:run
mvn -pl notification-service spring-boot:run
mvn -pl cart-service spring-boot:run
mvn -pl order-service spring-boot:run
mvn -pl api-gateway spring-boot:run
```
