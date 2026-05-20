# Delta Super Mart Cashier Documentation

## Overview

Delta Super Mart Cashier is a JavaFX point-of-sale system for a supermarket cashier workflow. It supports product browsing, manual item ID entry, barcode image loading, cart editing, Philippine peso pricing, VAT-inclusive checkout, receipt printing, employee cashier tracking, and an admin console for inventory and transaction review.

The application is written in Java 17 and uses SQLite through JDBC for local embedded storage.

## Main Features

- Cashier sign-in before the POS becomes usable
- Employee registration from the startup cashier dialog
- Searchable and filterable product catalog
- Manual product entry by item ID, including IDs with or without leading zeroes
- Product image catalog with clickable product cards
- Barcode image loading through ZXing
- Editable cart quantities
- Philippine peso currency formatting
- VAT-inclusive tax calculation using 12% VAT
- Checkout flow with received amount and change calculation
- Printable receipt preview
- Receipt text files saved locally
- Admin passcode protection
- Product restocking and price updates
- Employee sales summaries
- Full transaction history with cashier filters and line-item details

## Technology Stack

| Layer | Technology |
| --- | --- |
| Language | Java 17+ |
| UI | JavaFX |
| Build Tool | Maven |
| Database | SQLite |
| Database Access | JDBC |
| Barcode Image Decode | ZXing |
| Runtime Assets | JavaFX resources and generated local data files |

## Project Structure

```text
supermarket-pos/
├── .gitignore
├── DOCUMENTATION.md
├── README.md
├── pom.xml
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

## Running The App

From Bash or Terminal:

```bash
cd "/Users/drewbasadre/Documents/New project/supermarket-pos"
mvn javafx:run
```

For a clean rebuild:

```bash
cd "/Users/drewbasadre/Documents/New project/supermarket-pos"
mvn clean javafx:run
```

## First Launch Behavior

When the app starts, it creates local runtime data under `data/`:

- `data/supermarket-pos.db`
- `data/barcodes/`
- `data/product-images/`
- `data/receipts/`

These generated runtime files are ignored by Git so the repository stays clean.

The database is seeded with 100 Philippine supermarket products the first time the app runs.

## Cashier Workflow

1. Launch the app.
2. Select an existing cashier or register a new employee.
3. Use the product browser, item ID entry, barcode image loading, or image catalog to add products.
4. Set the quantity before adding, or edit the `Qty` cell directly in the cart.
5. Press `Checkout`.
6. Enter the received amount.
7. The system calculates change, records the transaction, updates stock, saves a receipt, and opens a printable receipt preview.

## Product Entry Methods

### Browse Items

The cashier can search by:

- Item ID
- Product name
- Category
- Size or weight

The category filter narrows the table to one product group.

### Manual Item ID

Manual entry supports full and shortened item IDs:

| Typed ID | Normalized ID |
| --- | --- |
| `1` | `001` |
| `11` | `011` |
| `100` | `100` |

### Image Catalog

The `Image Catalog` window shows product cards with generated product images. Double-click a card or use its `Add` button to add that product to the cart.

### Barcode Image Loading

The app generates barcode PNG files for each product in `data/barcodes/`. Use `Load Barcode Image` to select a barcode image file. ZXing decodes the barcode and the matching item is added to the cart.

## Checkout And Tax Calculation

The app uses Philippine-style VAT-inclusive pricing.

VAT rate:

```text
12%
```

For a VAT-inclusive total:

```text
VAT = Total * 0.12 / 1.12
VATable Sales = Total - VAT
```

Checkout records:

- Receipt number
- Cashier name
- Date and time
- Line items
- VATable sales
- VAT
- Total
- Received amount
- Change

## Receipts

Receipts are shown in a printable preview dialog after checkout.

Receipt text files are saved in:

```text
data/receipts/
```

The receipt includes:

- Store/app name
- App version
- Receipt number
- Cashier
- Transaction date
- Product line items
- VAT details
- Payment and change

## Admin Console

Admin access is protected by a 4-digit passcode.

```text
1234
```

The admin console has three tabs.

### Inventory Tab

Admin users can:

- Select a product
- Add stock
- Change product price

### Employees Tab

Shows employee sales summaries:

- Employee name
- Registration date
- Number of transactions
- Total sales

### Transactions Tab

Shows all previous transactions. Admin users can:

- Filter by all employees or one cashier
- View receipt number, cashier, time, total, received amount, and change
- Select a transaction to view detailed line items

## Database Design

The app uses SQLite and creates these main tables.

### Products

Stores the supermarket catalog.

| Column | Description |
| --- | --- |
| `Barcode_ID` | Product/item ID |
| `Category` | Product category |
| `Name` | Product name |
| `Size_Weight` | Size or weight |
| `Price` | Product price in PHP |
| `Stock_Quantity` | Available stock |

### Employees

Stores registered cashiers.

| Column | Description |
| --- | --- |
| `Employee_ID` | Employee primary key |
| `Name` | Employee name |
| `Created_At` | Registration timestamp |

### Transactions

Stores receipt-level checkout records.

| Column | Description |
| --- | --- |
| `Transaction_ID` | Receipt number |
| `Employee_ID` | Cashier foreign key |
| `Cashier_Name` | Cashier name snapshot |
| `Transaction_Time` | Checkout timestamp |
| `Vatable_Sales` | VATable sales amount |
| `Vat` | VAT amount |
| `Total` | Receipt total |
| `Received_Amount` | Cash received |
| `Change_Amount` | Change given |

### Transaction_Items

Stores line items for each transaction.

| Column | Description |
| --- | --- |
| `Transaction_ID` | Parent receipt |
| `Barcode_ID` | Product/item ID |
| `Product_Name` | Product name snapshot |
| `Category` | Product category snapshot |
| `Size_Weight` | Size or weight snapshot |
| `Unit_Price` | Unit price at checkout |
| `Quantity` | Quantity sold |
| `Line_Total` | Quantity multiplied by unit price |

## Important Classes

| Class | Purpose |
| --- | --- |
| `SupermarketPosApp` | Main JavaFX UI and application flow |
| `DatabaseHelper` | SQLite/JDBC setup, queries, inventory updates, and transaction logging |
| `Product` | Immutable product record |
| `CartItem` | Cart row model with editable quantity |
| `Employee` | Registered cashier record |
| `EmployeeSalesSummary` | Admin employee sales summary record |
| `TransactionSummary` | Receipt-level transaction record |
| `TransactionLine` | Transaction line-item record |

## Troubleshooting

### Maven is missing

Install Maven:

```bash
brew install maven
```

### Java version is too old

Install Java 17 or newer:

```bash
brew install openjdk@17
```

### Product catalog looks outdated

Delete the generated database and relaunch:

```bash
rm -f data/supermarket-pos.db
mvn javafx:run
```

The app will recreate and reseed the database.

### Receipts or barcodes are missing

Relaunch the app. It recreates the required runtime folders automatically:

```bash
mvn javafx:run
```

## Notes For Future Improvements

- Add CSV import/export for products
- Add real product image importing by item ID
- Add role-based admin permissions
- Add daily sales reports
- Add low-stock alerts
- Add support for MySQL or PostgreSQL by swapping the JDBC driver and SQL dialect details
