# Supermarket POS

A Java 17+ JavaFX point-of-sale prototype for a supermarket. It uses SQLite through JDBC, seeds a 100-item Philippine grocery catalog, supports manual item ID entry, decodes barcode image files, and prints checkout receipts.

For a full user and technical guide, see [DOCUMENTATION.md](DOCUMENTATION.md).

## Project Structure

```text
supermarket-pos/
├── pom.xml
├── README.md
├── DOCUMENTATION.md
└── src/
    └── main/
        ├── java/com/example/supermarketpos/
        │   ├── CartItem.java
        │   ├── DatabaseHelper.java
        │   ├── Employee.java
        │   ├── EmployeeSalesSummary.java
        │   ├── Product.java
        │   ├── SupermarketPosApp.java
        │   ├── TransactionLine.java
        │   └── TransactionSummary.java
        └── resources/
            ├── delta-logo.png
            └── styles.css
```

## Product Catalog

The app seeds item IDs `001` through `100` from the Philippine supermarket catalog in `DatabaseHelper.java`. Use the searchable product picker, filter by category, or enter an item ID manually.

Sample item IDs:

| Item ID | Product |
| --- | --- |
| `001` | Sinandomeng Rice |
| `011` | Century Tuna Flakes in Oil |
| `043` | White Eggs (Large) |
| `057` | Fresh Whole Chicken |
| `084` | Coca-Cola Original |
| `100` | Joy Dishwashing Liquid Lemon |

The SQLite database is created at `data/supermarket-pos.db` when the app starts.

## Cashier and Admin

- The app asks for the cashier on duty before the POS opens. Existing cashiers can be selected, and new employees can be registered from that startup dialog.
- Prices display in Philippine pesos.
- Receipt totals use 12% VAT-inclusive Philippine-style tax math.
- Select products from the Browse Items table, filter by category, search by name/category/size/ID, choose a quantity, then add to cart.
- Use `Image Catalog` to open a product-card picker with generated item images in a grid.
- Manual entry supports item IDs with or without leading zeroes, such as `1` or `001`.
- The app generates barcode PNGs for every product in `data/barcodes`.
- The app generates product image tiles for every product in `data/product-images`.
- Use `Open Barcode Folder` to browse the generated barcode repository, or `Load Barcode Image` to select a barcode image and add its product to the cart.
- Edit cart quantities directly by double-clicking a cart row's `Qty` cell and typing the new quantity.
- Checkout asks for the received amount, calculates change, saves a receipt text file, and opens a printable receipt.
- Admin inventory is protected by the 4-digit passcode `1234`.
- Admin users can restock products and update prices.
- The admin console includes employee sales summaries and a transaction history tab for all cashiers or one selected cashier.
- Every checkout is logged with cashier name, receipt number, VATable sales, VAT, total, received amount, change, and line-item details.

## Compile and Run on macOS

1. Install Java 17 or newer:

   ```bash
   brew install openjdk@17
   ```

2. Install Maven if it is not already available:

   ```bash
   brew install maven
   ```

3. Run the app:

   ```bash
   cd supermarket-pos
   mvn clean javafx:run
   ```

## Notes

- The code uses standard JDBC, so the database layer can be adapted to MySQL or PostgreSQL by changing the JDBC URL, driver dependency, and SQL dialect details.
