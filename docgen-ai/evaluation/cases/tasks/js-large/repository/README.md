# Storefront

The part of a shop that knows about money: products, carts, prices, shipping, orders and reports. It has no
dependencies, and every price is in cents.

| Folder | What it has |
|---|---|
| `src/catalog` | Products, categories, search and stock |
| `src/cart` | What a customer is going to buy |
| `src/pricing` | Prices, coupons, gift cards and what to pay |
| `src/shipping` | Zones, carriers, quotes and labels |
| `src/orders` | Orders, from the purchase to the return |
| `src/customers` | Customers, addresses and points |
| `src/payments` | Cards, instalments, refunds and receipts |
| `src/messages` | What the customer reads |
| `src/reports` | What the shop reads |
| `src/shared` | Small functions that the others use |

Run the tests with `node --test`.
