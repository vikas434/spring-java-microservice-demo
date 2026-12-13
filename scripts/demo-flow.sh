#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"

pretty() {
  if command -v python3 >/dev/null 2>&1; then
    python3 -m json.tool
  else
    cat
  fi
}

echo "============================================================"
echo "1. Gateway & Microservice Mesh Health"
echo "============================================================"
curl -fsS "${GATEWAY_URL}/api/gateway/health" | pretty

echo ""
echo "============================================================"
echo "2. Seeded In-Memory Product Catalog (product-service)"
echo "============================================================"
curl -fsS "${GATEWAY_URL}/api/products" | pretty

echo ""
echo "============================================================"
echo "3. Initial Stock for SKU-KEYBD-02 (inventory-service)"
echo "============================================================"
curl -fsS "${GATEWAY_URL}/api/inventory/SKU-KEYBD-02" | pretty

echo ""
echo "============================================================"
echo "4. Add 2x Mechanical Keyboard to CUST-1001 Cart (cart-service)"
echo "============================================================"
curl -fsS -X POST "${GATEWAY_URL}/api/carts/CUST-1001/items" \
  -H "Content-Type: application/json" \
  -d '{"sku":"SKU-KEYBD-02","quantity":2}' | pretty

echo ""
echo "============================================================"
echo "5. Simulate Declined Payment -> Saga Stock Rollback (order-service)"
echo "============================================================"
curl -sS -X POST "${GATEWAY_URL}/api/orders/checkout/CUST-1001" \
  -H "Content-Type: application/json" \
  -d '{"paymentMethod":"DECLINED_CARD"}' | pretty

echo ""
echo "--> Stock after Saga rollback (still untouched!):"
curl -fsS "${GATEWAY_URL}/api/inventory/SKU-KEYBD-02" | pretty

echo ""
echo "============================================================"
echo "6. Checkout Cart with CREDIT_CARD -> Order Confirmed!"
echo "============================================================"
curl -fsS -X POST "${GATEWAY_URL}/api/orders/checkout/CUST-1001" \
  -H "Content-Type: application/json" \
  -d '{"paymentMethod":"CREDIT_CARD"}' | pretty

echo ""
echo "--> Stock after confirmed checkout (deducted by 2):"
curl -fsS "${GATEWAY_URL}/api/inventory/SKU-KEYBD-02" | pretty

echo ""
echo "============================================================"
echo "7. Dispatched Notifications for CUST-1001 (notification-service)"
echo "============================================================"
curl -fsS "${GATEWAY_URL}/api/notifications?customerId=CUST-1001" | pretty
