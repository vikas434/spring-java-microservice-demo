# Capstone: coupon codes at checkout

This is the brief for the capstone of the Context and Harness Engineering course. Your harness gets this
repo and one feature to build. Nobody types into it once it starts. The tests decide whether it worked.

Everything you need is in this file and in the repo. There are no hidden tests: the verifier is
[`CouponCheckoutAcceptanceTest.java`](e2e-tests/src/test/java/com/demo/ecommerce/e2e/capstone/CouponCheckoutAcceptanceTest.java),
and you can read it before you start.

---

## 1. The feature

Customers can enter a coupon code when they place an order. The order service checks the code, takes
the discount off the order total, and charges the payment service the discounted amount.

There are two coupons. They live in code in `order-service`; there is no coupon service or store.

| Code | Discount | Condition |
| :--- | :--- | :--- |
| `SAVE10` | 10% of the subtotal, rounded to cents (half up) | none |
| `FLAT20` | 20.00 off | the subtotal is at least 100.00 |

The subtotal is the sum of the line subtotals, as the order service already computes it today.

## 2. Acceptance criteria

Each line below is one test in the verifier.

1. **SAVE10 at cart checkout.** `POST /api/orders/checkout/{customerId}` with `"couponCode": "SAVE10"`
   confirms the order (201). The order shows `"couponCode": "SAVE10"`, `discountAmount` is 10% of the
   subtotal, and `totalAmount` is the subtotal minus the discount. The payment record is for the
   discounted `totalAmount`.
2. **Codes are forgiving.** `"  save10 "` works the same as `"SAVE10"`: trimmed and case-insensitive. The
   order shows the code in upper case.
3. **FLAT20 at or above the minimum.** A subtotal of 119.50 with `FLAT20` gives `discountAmount` 20.00 and
   `totalAmount` 99.50.
4. **FLAT20 below the minimum is refused.** A subtotal under 100.00 with `FLAT20` returns **409 Conflict**
   with `"success": false` and a message that names the code. Nothing changes: no stock moves, no order
   is stored, and the cart keeps its items.
5. **An unknown code is refused early.** `"BOGUS"` returns **409 Conflict** with `"success": false` and a
   message that names the code. The order service refuses it before it reserves stock or calls the payment
   service, so stock (available and reserved), orders, payments and the cart are all unchanged.
6. **The direct order endpoint works too, and no code means no discount.** `POST /api/orders` accepts the
   same optional `couponCode`. A missing or blank code means no coupon: `couponCode` is `null`,
   `discountAmount` is `0`, and `totalAmount` is the plain subtotal, exactly as today.

And one rule that is not a new test: **every existing test keeps passing.** Orders placed without a
coupon behave exactly as they do now.

## 3. Examples

Start the services (`./scripts/start-all.sh`) and call them through the gateway on port 8080. The
README's curl cookbook (section 6) shows the calls that exist today.

Two keyboards (119.50 each) and one mouse (69.00) make a subtotal of 308.00:

```bash
curl -s -X POST localhost:8080/api/carts/CUST-1001/items -H 'Content-Type: application/json' \
  -d '{"sku":"SKU-KEYBD-02","quantity":2}'
curl -s -X POST localhost:8080/api/carts/CUST-1001/items -H 'Content-Type: application/json' \
  -d '{"sku":"SKU-MOUSE-03","quantity":1}'

curl -s -X POST localhost:8080/api/orders/checkout/CUST-1001 -H 'Content-Type: application/json' \
  -d '{"paymentMethod":"CREDIT_CARD","couponCode":"SAVE10"}'
```

Response, `201 Created` (fields you know from today are shortened to `...`):

```json
{
  "success": true,
  "message": "Order confirmed",
  "data": {
    "id": "ORD-...",
    "customerId": "CUST-1001",
    "items": [ ... ],
    "totalAmount": 277.20,
    "status": "CONFIRMED",
    "paymentId": "PAY-...",
    "couponCode": "SAVE10",
    "discountAmount": 30.80,
    "...": "..."
  }
}
```

The same order placed directly:

```bash
curl -s -X POST localhost:8080/api/orders -H 'Content-Type: application/json' \
  -d '{"customerId":"CUST-1002","items":[{"sku":"SKU-LAPTOP-01","quantity":1}],"paymentMethod":"CREDIT_CARD","couponCode":"SAVE10"}'
# totalAmount 1169.10, discountAmount 129.90
```

A refused code, `409 Conflict`:

```json
{ "success": false, "message": "Unknown coupon code: BOGUS", "data": null, "timestamp": "..." }
```

The exact wording of the message is yours, as long as it contains the code.

## 4. Where to look

- `order-service/.../OrderOrchestrationService.java`: `checkoutCart()` turns the cart into a
  `CreateOrderRequest` and calls `createOrder()`, which prices the items, reserves stock, takes the payment
  and stores the order. This is where the feature goes.
- `common-lib/.../dto/`: the JSON shapes, as Java records: `CheckoutCartRequest`, `CreateOrderRequest`,
  `OrderDto`.
- `common-lib/.../api/GlobalExceptionHandler.java`: which exception becomes which HTTP status.
- `e2e-tests/.../EcommerceMicroservicesE2ETest.java`: the existing end-to-end test. It boots all eight
  services in one JVM and calls them through the gateway. The acceptance tests work the same way.
- `README.md`: section 2.4 (the checkout saga) and section 7 (the API reference).

## 5. Gotchas

These are the places where a first attempt usually breaks.

1. **Records are positional.** If you add fields to `OrderDto`, every `new OrderDto(...)` must change too.
   There are three in `OrderOrchestrationService` (confirmed, payment failed, cancelled). Search for them
   all before you build.
2. **You may not edit tests, and the existing E2E test calls `new CheckoutCartRequest("DECLINED_CARD")`
   with one argument.** If you add a field to that record, keep a one-argument constructor as well. The
   same goes for `CreateOrderRequest`, which `checkoutCart()` builds with three arguments today.
3. **Check the code before you touch anything.** Reserving stock or charging a payment and then refusing the
   coupon leaves side effects behind. Test 5 checks for them.
4. **Money is `BigDecimal`.** Use `setScale(2, RoundingMode.HALF_UP)` for the 10%, and `compareTo`, not
   `equals`, to compare amounts (`100.00` and `100` are not `equals`).
5. **Refusals are 409.** `GlobalExceptionHandler` already turns a `BusinessRuleException` into 409 with
   `"success": false`. You do not need a new handler.
6. **Blank is not an error.** Do not put `@NotBlank` on `couponCode`: an empty string means no coupon.
7. **Run the narrow test while you work.** A full build boots the eight services twice. This runs only the
   acceptance tests (and compiles what they need):

   ```bash
   mvn -q -B -o -Pcapstone -pl e2e-tests -am test -Dtest=CouponCheckoutAcceptanceTest -Dsurefire.failIfNoSpecifiedTests=false
   ```

   The `-o` (offline) flag only works once the Maven cache is warm, so run `mvn -B -Pcapstone test` once
   before your harness starts (it downloads everything; six acceptance tests fail, which is expected).
   The course harness's shell tool stops a command after 120 seconds, and a cold first build takes longer.
8. **`mvn test` alone skips the acceptance tests.** They carry the JUnit tag `capstone`, and only the
   `capstone` profile (`-Pcapstone`) runs them. That keeps the repo's CI green.

## 6. How the capstone runs

Same repo, same feature, same model (`gemini-3.1-flash-lite`, free tier, your own key) for everyone.

| Time | What you do |
| :--- | :--- |
| 2:00 | The brief (this file). |
| 2:10 | Prepare. Write down the **goal**, then **what matters** in this repo (build tool, test command, where the code goes, the gotchas). Turn that into a **skill** your harness can load. Write your **prompt in phases**: plan, build, test, verify. Make the last phase the **verifier**: run the acceptance tests and fix until they pass. |
| 2:25 | **Run it headless.** Start your harness on a fresh clone with your prompt, and let it work. No typing into it, no approvals. |
| 2:50 | Score it and post your row. |

**Rules**

1. Your harness works only in your own clone of this repo, in its most permissive mode (it is headless,
   so nobody is there to approve). Your harness, its system prompt and its skills are yours to change
   before the run. The repo is not, except through the harness.
2. Do not edit, delete, disable or skip any test. The scorer checks that every test file that ships with the repo is
   unchanged and that no test was removed or disabled. You may add new test files.
3. One scored run. If your harness crashes, you may resume the same session; turns and tokens add up.

**Scoring**

1. **Qualify:** every test passes with `mvn -B -Pcapstone test`, 6 of 6 acceptance tests included, and the
   rules above hold.
2. Among qualified runs, **fewest tokens** (input plus output, for the whole run, sub-agents included) wins.
3. A tie on tokens goes to **fewest turns**.

## 7. Score your run

Your harness should print its totals at the end of a headless run as one JSON line, for example:

```json
{"turns": 23, "input_tokens": 151240, "output_tokens": 4310}
```

The course harness does this with `--stats`. If yours does not yet, add it: count one turn per model call
in the main loop, and add up the token counts the Gemini API returns in `usageMetadata`
(`promptTokenCount` and `candidatesTokenCount`) for every call, sub-agents included.

Save your harness's output to a file, then run the scorer from the repo root:

```bash
# for example: python -m <your_harness> -p "$(cat prompt.txt)" --stats 2> run.log
python3 scripts/capstone_score.py --name <you> --stats run.log
```

If you have no stats line, pass the numbers yourself: `--tokens 155550 --turns 23`. Add `--offline` when
the Maven cache is warm.

The scorer checks the rules, runs `mvn -B -Pcapstone test`, and prints one line:

```
SCORE | asha | qualified yes | tests 11/11 | acceptance 6/6 | tokens 155,550 | turns 23
```

Post that line in the class chat. The full details are in `capstone-scorecard.json`.
