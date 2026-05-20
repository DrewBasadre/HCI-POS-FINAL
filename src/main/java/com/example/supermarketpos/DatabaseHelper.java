package com.example.supermarketpos;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class DatabaseHelper {
    private static final String CATALOG_VERSION = "philippines-100-v1";
    private static final int DEFAULT_STOCK_QUANTITY = 50;

    private final Path databaseFile;
    private final String jdbcUrl;

    public DatabaseHelper(Path databaseFile) {
        this.databaseFile = databaseFile.toAbsolutePath().normalize();
        this.jdbcUrl = "jdbc:sqlite:" + this.databaseFile;
    }

    public void initialize() throws SQLException {
        createDatabaseDirectory();

        try (Connection connection = connect();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS App_Metadata (
                        Metadata_Key TEXT PRIMARY KEY,
                        Metadata_Value TEXT NOT NULL
                    )
                    """);
            createProductsTable(statement);
            createEmployeeAndTransactionTables(statement);

            if (!CATALOG_VERSION.equals(readMetadata(connection, "catalog_version"))) {
                statement.executeUpdate("DROP TABLE IF EXISTS Products");
                createProductsTable(statement);
                seedProducts(connection);
                writeMetadata(connection, "catalog_version", CATALOG_VERSION);
            }
        }
    }

    public List<Employee> listEmployees() throws SQLException {
        String sql = """
                SELECT Employee_ID, Name, Created_At
                FROM Employees
                ORDER BY Name
                """;
        List<Employee> employees = new ArrayList<>();

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                employees.add(toEmployee(resultSet));
            }
        }

        return employees;
    }

    public Employee registerEmployee(String name) throws SQLException {
        String normalizedName = normalizeEmployeeName(name);
        String insertSql = """
                INSERT INTO Employees (Name)
                VALUES (?)
                ON CONFLICT(Name) DO NOTHING
                """;

        try (Connection connection = connect();
             PreparedStatement insert = connection.prepareStatement(insertSql)) {
            insert.setString(1, normalizedName);
            insert.executeUpdate();
        }

        return findEmployeeByName(normalizedName)
                .orElseThrow(() -> new SQLException("Unable to register employee: " + normalizedName));
    }

    public Optional<Employee> findEmployeeByName(String name) throws SQLException {
        String normalizedName = normalizeEmployeeName(name);
        String sql = """
                SELECT Employee_ID, Name, Created_At
                FROM Employees
                WHERE Name = ?
                """;

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, normalizedName);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return Optional.of(toEmployee(resultSet));
                }
            }
        }

        return Optional.empty();
    }

    public long saveTransaction(
            Employee employee,
            List<CartItem> cartItems,
            BigDecimal vatableSales,
            BigDecimal vat,
            BigDecimal total,
            BigDecimal receivedAmount,
            BigDecimal changeAmount
    ) throws SQLException {
        if (employee == null) {
            throw new SQLException("No cashier is signed in.");
        }
        if (cartItems.isEmpty()) {
            throw new SQLException("Cart is empty.");
        }

        String lookupSql = "SELECT Stock_Quantity FROM Products WHERE Barcode_ID = ?";
        String updateSql = "UPDATE Products SET Stock_Quantity = Stock_Quantity - ? WHERE Barcode_ID = ?";
        String transactionSql = """
                INSERT INTO Transactions (
                    Employee_ID,
                    Cashier_Name,
                    Vatable_Sales,
                    Vat,
                    Total,
                    Received_Amount,
                    Change_Amount
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;
        String itemSql = """
                INSERT INTO Transaction_Items (
                    Transaction_ID,
                    Barcode_ID,
                    Product_Name,
                    Category,
                    Size_Weight,
                    Unit_Price,
                    Quantity,
                    Line_Total
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;

        try (Connection connection = connect()) {
            connection.setAutoCommit(false);

            try (PreparedStatement lookup = connection.prepareStatement(lookupSql);
                 PreparedStatement update = connection.prepareStatement(updateSql);
                 PreparedStatement transaction = connection.prepareStatement(
                         transactionSql,
                         Statement.RETURN_GENERATED_KEYS
                 );
                 PreparedStatement itemStatement = connection.prepareStatement(itemSql)) {
                for (CartItem item : cartItems) {
                    lookup.setString(1, item.getBarcodeId());
                    int currentStock;

                    try (ResultSet resultSet = lookup.executeQuery()) {
                        if (!resultSet.next()) {
                            throw new SQLException("Product no longer exists: " + item.getBarcodeId());
                        }
                        currentStock = resultSet.getInt("Stock_Quantity");
                    }

                    if (currentStock < item.getQuantity()) {
                        throw new SQLException("Insufficient stock for " + item.getName()
                                + ". Available: " + currentStock + ", requested: " + item.getQuantity());
                    }

                    update.setInt(1, item.getQuantity());
                    update.setString(2, item.getBarcodeId());
                    update.addBatch();
                }

                transaction.setInt(1, employee.id());
                transaction.setString(2, employee.name());
                transaction.setString(3, vatableSales.toPlainString());
                transaction.setString(4, vat.toPlainString());
                transaction.setString(5, total.toPlainString());
                transaction.setString(6, receivedAmount.toPlainString());
                transaction.setString(7, changeAmount.toPlainString());
                transaction.executeUpdate();

                long transactionId;
                try (ResultSet generatedKeys = transaction.getGeneratedKeys()) {
                    if (!generatedKeys.next()) {
                        throw new SQLException("Unable to create transaction record.");
                    }
                    transactionId = generatedKeys.getLong(1);
                }

                for (CartItem item : cartItems) {
                    itemStatement.setLong(1, transactionId);
                    itemStatement.setString(2, item.getBarcodeId());
                    itemStatement.setString(3, item.getName());
                    itemStatement.setString(4, item.getCategory());
                    itemStatement.setString(5, item.getSizeWeight());
                    itemStatement.setString(6, item.getUnitPrice().toPlainString());
                    itemStatement.setInt(7, item.getQuantity());
                    itemStatement.setString(8, item.getLineTotal().toPlainString());
                    itemStatement.addBatch();
                }

                update.executeBatch();
                itemStatement.executeBatch();
                connection.commit();
                return transactionId;
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public List<TransactionSummary> listTransactions(Optional<Integer> employeeId) throws SQLException {
        String sql = """
                SELECT
                    Transaction_ID,
                    Employee_ID,
                    Cashier_Name,
                    Transaction_Time,
                    Vatable_Sales,
                    Vat,
                    Total,
                    Received_Amount,
                    Change_Amount
                FROM Transactions
                WHERE (? IS NULL OR Employee_ID = ?)
                ORDER BY Transaction_ID DESC
                """;
        List<TransactionSummary> transactions = new ArrayList<>();

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            if (employeeId.isPresent()) {
                statement.setInt(1, employeeId.get());
                statement.setInt(2, employeeId.get());
            } else {
                statement.setNull(1, java.sql.Types.INTEGER);
                statement.setNull(2, java.sql.Types.INTEGER);
            }

            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    transactions.add(toTransactionSummary(resultSet));
                }
            }
        }

        return transactions;
    }

    public List<TransactionLine> listTransactionLines(long transactionId) throws SQLException {
        String sql = """
                SELECT Barcode_ID, Product_Name, Category, Size_Weight, Unit_Price, Quantity, Line_Total
                FROM Transaction_Items
                WHERE Transaction_ID = ?
                ORDER BY Transaction_Item_ID
                """;
        List<TransactionLine> lines = new ArrayList<>();

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, transactionId);

            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    lines.add(toTransactionLine(resultSet));
                }
            }
        }

        return lines;
    }

    public List<EmployeeSalesSummary> listEmployeeSalesSummaries() throws SQLException {
        String sql = """
                SELECT
                    e.Employee_ID,
                    e.Name,
                    e.Created_At,
                    COUNT(t.Transaction_ID) AS Transaction_Count,
                    COALESCE(SUM(t.Total), 0) AS Total_Sales
                FROM Employees e
                LEFT JOIN Transactions t ON t.Employee_ID = e.Employee_ID
                GROUP BY e.Employee_ID, e.Name, e.Created_At
                ORDER BY e.Name
                """;
        List<EmployeeSalesSummary> summaries = new ArrayList<>();

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                Employee employee = toEmployee(resultSet);
                summaries.add(new EmployeeSalesSummary(
                        employee,
                        resultSet.getInt("Transaction_Count"),
                        new BigDecimal(resultSet.getString("Total_Sales")).setScale(2, RoundingMode.HALF_UP)
                ));
            }
        }

        return summaries;
    }

    public Optional<Product> findProductByBarcode(String barcodeId) throws SQLException {
        String sql = """
                SELECT Barcode_ID, Category, Name, Size_Weight, Price, Stock_Quantity
                FROM Products
                WHERE Barcode_ID = ?
                """;

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, barcodeId);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return Optional.of(toProduct(resultSet));
                }
            }
        }

        return Optional.empty();
    }

    public Map<String, Product> listProducts() throws SQLException {
        String sql = """
                SELECT Barcode_ID, Category, Name, Size_Weight, Price, Stock_Quantity
                FROM Products
                ORDER BY Category, Name
                """;
        Map<String, Product> products = new LinkedHashMap<>();

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                Product product = toProduct(resultSet);
                products.put(product.barcodeId(), product);
            }
        }

        return products;
    }

    public void decrementStock(List<CartItem> cartItems) throws SQLException {
        String lookupSql = "SELECT Stock_Quantity FROM Products WHERE Barcode_ID = ?";
        String updateSql = "UPDATE Products SET Stock_Quantity = Stock_Quantity - ? WHERE Barcode_ID = ?";

        try (Connection connection = connect()) {
            connection.setAutoCommit(false);

            try (PreparedStatement lookup = connection.prepareStatement(lookupSql);
                 PreparedStatement update = connection.prepareStatement(updateSql)) {
                for (CartItem item : cartItems) {
                    lookup.setString(1, item.getBarcodeId());
                    int currentStock;

                    try (ResultSet resultSet = lookup.executeQuery()) {
                        if (!resultSet.next()) {
                            throw new SQLException("Product no longer exists: " + item.getBarcodeId());
                        }
                        currentStock = resultSet.getInt("Stock_Quantity");
                    }

                    if (currentStock < item.getQuantity()) {
                        throw new SQLException("Insufficient stock for " + item.getName()
                                + ". Available: " + currentStock + ", requested: " + item.getQuantity());
                    }

                    update.setInt(1, item.getQuantity());
                    update.setString(2, item.getBarcodeId());
                    update.addBatch();
                }

                update.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                connection.rollback();
                throw exception;
            } finally {
                connection.setAutoCommit(true);
            }
        }
    }

    public void restockProduct(String barcodeId, int quantityToAdd) throws SQLException {
        if (quantityToAdd <= 0) {
            throw new SQLException("Restock quantity must be greater than zero.");
        }

        String sql = """
                UPDATE Products
                SET Stock_Quantity = Stock_Quantity + ?
                WHERE Barcode_ID = ?
                """;

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, quantityToAdd);
            statement.setString(2, barcodeId);

            if (statement.executeUpdate() == 0) {
                throw new SQLException("Product not found: " + barcodeId);
            }
        }
    }

    public void updateProductPrice(String barcodeId, BigDecimal newPrice) throws SQLException {
        if (newPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new SQLException("Price cannot be negative.");
        }

        String sql = """
                UPDATE Products
                SET Price = ?
                WHERE Barcode_ID = ?
                """;

        try (Connection connection = connect();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, newPrice.toPlainString());
            statement.setString(2, barcodeId);

            if (statement.executeUpdate() == 0) {
                throw new SQLException("Product not found: " + barcodeId);
            }
        }
    }

    public Path getDatabaseFile() {
        return databaseFile;
    }

    private Connection connect() throws SQLException {
        Connection connection = DriverManager.getConnection(jdbcUrl);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.execute("PRAGMA journal_mode = WAL");
        }
        return connection;
    }

    private void createProductsTable(Statement statement) throws SQLException {
        statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Products (
                    Barcode_ID TEXT PRIMARY KEY,
                    Category TEXT NOT NULL,
                    Name TEXT NOT NULL,
                    Size_Weight TEXT NOT NULL,
                    Price NUMERIC NOT NULL CHECK (Price >= 0),
                    Stock_Quantity INTEGER NOT NULL CHECK (Stock_Quantity >= 0)
                )
                """);
    }

    private void createEmployeeAndTransactionTables(Statement statement) throws SQLException {
        statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Employees (
                    Employee_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    Name TEXT NOT NULL UNIQUE,
                    Created_At TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
                )
                """);
        statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Transactions (
                    Transaction_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    Employee_ID INTEGER NOT NULL,
                    Cashier_Name TEXT NOT NULL,
                    Transaction_Time TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
                    Vatable_Sales NUMERIC NOT NULL,
                    Vat NUMERIC NOT NULL,
                    Total NUMERIC NOT NULL,
                    Received_Amount NUMERIC NOT NULL,
                    Change_Amount NUMERIC NOT NULL,
                    FOREIGN KEY(Employee_ID) REFERENCES Employees(Employee_ID)
                )
                """);
        statement.executeUpdate("""
                CREATE TABLE IF NOT EXISTS Transaction_Items (
                    Transaction_Item_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                    Transaction_ID INTEGER NOT NULL,
                    Barcode_ID TEXT NOT NULL,
                    Product_Name TEXT NOT NULL,
                    Category TEXT NOT NULL,
                    Size_Weight TEXT NOT NULL,
                    Unit_Price NUMERIC NOT NULL,
                    Quantity INTEGER NOT NULL,
                    Line_Total NUMERIC NOT NULL,
                    FOREIGN KEY(Transaction_ID) REFERENCES Transactions(Transaction_ID)
                )
                """);
    }

    private String readMetadata(Connection connection, String key) throws SQLException {
        String sql = "SELECT Metadata_Value FROM App_Metadata WHERE Metadata_Key = ?";

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, key);

            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? resultSet.getString("Metadata_Value") : null;
            }
        }
    }

    private void writeMetadata(Connection connection, String key, String value) throws SQLException {
        String sql = """
                INSERT INTO App_Metadata (Metadata_Key, Metadata_Value)
                VALUES (?, ?)
                ON CONFLICT(Metadata_Key) DO UPDATE SET Metadata_Value = excluded.Metadata_Value
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, key);
            statement.setString(2, value);
            statement.executeUpdate();
        }
    }

    private void seedProducts(Connection connection) throws SQLException {
        String sql = """
                INSERT INTO Products (Barcode_ID, Category, Name, Size_Weight, Price, Stock_Quantity)
                VALUES (?, ?, ?, ?, ?, ?)
                """;

        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (Product product : referenceProducts()) {
                statement.setString(1, product.barcodeId());
                statement.setString(2, product.category());
                statement.setString(3, product.name());
                statement.setString(4, product.sizeWeight());
                statement.setString(5, product.price().toPlainString());
                statement.setInt(6, product.stockQuantity());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private List<Product> referenceProducts() {
        return List.of(
                product("001", "Rice & Grains", "Sinandomeng Rice", "1 kg", "55.00"),
                product("002", "Rice & Grains", "Dinorado Rice", "1 kg", "65.00"),
                product("003", "Rice & Grains", "Jasmine Rice", "1 kg", "75.00"),
                product("004", "Rice & Grains", "Quaker Oats Quick Cook", "800 g", "165.00"),
                product("005", "Rice & Grains", "Gardenia Classic White Bread", "600 g", "75.00"),
                product("006", "Rice & Grains", "Gardenia High Fiber Wheat Bread", "600 g", "85.00"),
                product("007", "Rice & Grains", "Maya Original Hotcake Mix", "200 g", "45.00"),
                product("008", "Rice & Grains", "San Remo Spaghetti Pasta", "500 g", "85.00"),
                product("009", "Rice & Grains", "Del Monte Spaghetti Pasta", "900 g", "100.00"),
                product("010", "Rice & Grains", "Royal Premium Macaroni", "400 g", "60.00"),
                product("011", "Canned Goods", "Century Tuna Flakes in Oil", "155 g", "42.00"),
                product("012", "Canned Goods", "Century Tuna Flakes Hot & Spicy", "155 g", "42.00"),
                product("013", "Canned Goods", "555 Sardines in Tomato Sauce", "155 g", "22.00"),
                product("014", "Canned Goods", "Mega Sardines in Tomato Sauce", "155 g", "24.00"),
                product("015", "Canned Goods", "Argentina Corned Beef", "150 g", "40.00"),
                product("016", "Canned Goods", "Purefoods Star Corned Beef", "150 g", "85.00"),
                product("017", "Canned Goods", "Spam Luncheon Meat Classic", "340 g", "225.00"),
                product("018", "Canned Goods", "Maling Pork Luncheon Meat", "397 g", "110.00"),
                product("019", "Canned Goods", "CDO Meat Loaf", "150 g", "22.00"),
                product("020", "Canned Goods", "Hunt's Pork & Beans", "230 g", "35.00"),
                product("021", "Noodles & Instant Meals", "Lucky Me! Pancit Canton Original", "80 g", "15.00"),
                product("022", "Noodles & Instant Meals", "Lucky Me! Pancit Canton Kalamansi", "80 g", "15.00"),
                product("023", "Noodles & Instant Meals", "Lucky Me! Chicken Mami", "70 g", "12.00"),
                product("024", "Noodles & Instant Meals", "Lucky Me! Beef Mami", "70 g", "12.00"),
                product("025", "Noodles & Instant Meals", "Payless Xtra Big Pancit Canton", "130 g", "24.00"),
                product("026", "Noodles & Instant Meals", "Nissin Cup Noodles Seafood", "71 g", "38.00"),
                product("027", "Noodles & Instant Meals", "Ottogi Jin Ramen Mild", "120 g", "45.00"),
                product("028", "Noodles & Instant Meals", "Nongshim Shin Ramyun", "120 g", "55.00"),
                product("029", "Noodles & Instant Meals", "Samyang Hot Chicken Flavor Ramen", "140 g", "65.00"),
                product("030", "Noodles & Instant Meals", "Maggi Magic Sarap (14 pcs)", "8 g", "60.00"),
                product("031", "Condiments & Sauces", "Datu Puti Soy Sauce", "1 L", "55.00"),
                product("032", "Condiments & Sauces", "Silver Swan Soy Sauce", "1 L", "58.00"),
                product("033", "Condiments & Sauces", "Datu Puti White Vinegar", "1 L", "48.00"),
                product("034", "Condiments & Sauces", "Silver Swan White Vinegar", "1 L", "50.00"),
                product("035", "Condiments & Sauces", "UFC Banana Ketchup", "320 g", "35.00"),
                product("036", "Condiments & Sauces", "Jufran Banana Ketchup", "320 g", "35.00"),
                product("037", "Condiments & Sauces", "Del Monte Tomato Ketchup", "320 g", "55.00"),
                product("038", "Condiments & Sauces", "Mang Tomas All-Around Sarsa", "330 g", "45.00"),
                product("039", "Condiments & Sauces", "Mama Sita's Oyster Sauce", "405 g", "75.00"),
                product("040", "Condiments & Sauces", "Golden Fiesta Palm Oil", "1 L", "115.00"),
                product("041", "Condiments & Sauces", "Minola Premium Cooking Oil", "1 L", "125.00"),
                product("042", "Condiments & Sauces", "Knorr Liquid Seasoning", "250 ml", "95.00"),
                product("043", "Dairy & Eggs", "White Eggs (Large)", "1 Dozen", "110.00"),
                product("044", "Dairy & Eggs", "Magnolia Fresh Milk", "1 L", "95.00"),
                product("045", "Dairy & Eggs", "Selecta Fortified Milk", "1 L", "85.00"),
                product("046", "Dairy & Eggs", "Nestle Bear Brand Powdered Milk", "320 g", "125.00"),
                product("047", "Dairy & Eggs", "Alaska Evaporated Milk", "370 ml", "35.00"),
                product("048", "Dairy & Eggs", "Alaska Sweetened Condensed Milk", "300 ml", "45.00"),
                product("049", "Dairy & Eggs", "Magnolia Cheezee", "165 g", "60.00"),
                product("050", "Dairy & Eggs", "Eden Cheese Original", "165 g", "65.00"),
                product("051", "Dairy & Eggs", "Dari Creme Classic Butter", "250 g", "120.00"),
                product("052", "Dairy & Eggs", "Anchor Salted Butter", "227 g", "145.00"),
                product("053", "Dairy & Eggs", "Nestle All Purpose Cream", "250 ml", "70.00"),
                product("054", "Meat & Seafood", "Fresh Pork Belly (Liempo)", "1 kg", "380.00"),
                product("055", "Meat & Seafood", "Fresh Pork Chop", "1 kg", "340.00"),
                product("056", "Meat & Seafood", "Fresh Lean Pork", "1 kg", "350.00"),
                product("057", "Meat & Seafood", "Fresh Whole Chicken", "1 kg", "220.00"),
                product("058", "Meat & Seafood", "Fresh Chicken Breast", "1 kg", "260.00"),
                product("059", "Meat & Seafood", "Fresh Beef Brisket", "1 kg", "420.00"),
                product("060", "Meat & Seafood", "Fresh Ground Pork", "1 kg", "320.00"),
                product("061", "Meat & Seafood", "Fresh Bangus (Milkfish)", "1 kg", "220.00"),
                product("062", "Meat & Seafood", "Fresh Tilapia", "1 kg", "160.00"),
                product("063", "Fresh Produce", "Garlic", "1 kg", "150.00"),
                product("064", "Fresh Produce", "Red Onion", "1 kg", "140.00"),
                product("065", "Fresh Produce", "White Onion", "1 kg", "130.00"),
                product("066", "Fresh Produce", "Tomatoes", "1 kg", "90.00"),
                product("067", "Fresh Produce", "Potatoes", "1 kg", "110.00"),
                product("068", "Fresh Produce", "Carrots", "1 kg", "100.00"),
                product("069", "Fresh Produce", "Cabbage", "1 kg", "80.00"),
                product("070", "Fresh Produce", "Calamansi", "1 kg", "70.00"),
                product("071", "Fresh Produce", "Cavendish Bananas", "1 kg", "75.00"),
                product("072", "Fresh Produce", "Fuji Apples", "1 pc", "35.00"),
                product("073", "Snacks & Sweets", "Jack 'n Jill Piattos Cheese", "85 g", "35.00"),
                product("074", "Snacks & Sweets", "Jack 'n Jill Nova Multigrain Snacks", "78 g", "35.00"),
                product("075", "Snacks & Sweets", "Potato Corner BBQ Fries (Packaged)", "100 g", "65.00"),
                product("076", "Snacks & Sweets", "Oishi Prawn Crackers", "60 g", "18.00"),
                product("077", "Snacks & Sweets", "Boy Bawang Garlic", "100 g", "22.00"),
                product("078", "Snacks & Sweets", "M.Y. San SkyFlakes Crackers (10 pcs)", "25 g", "65.00"),
                product("079", "Snacks & Sweets", "M.Y. San Fita Crackers", "300 g", "60.00"),
                product("080", "Snacks & Sweets", "Oreo Vanilla Cookies", "133 g", "48.00"),
                product("081", "Snacks & Sweets", "Fibisco Chocolate Chip Cookies", "200 g", "75.00"),
                product("082", "Snacks & Sweets", "Jack 'n Jill Cloud 9 Chocolate", "28 g", "12.00"),
                product("083", "Snacks & Sweets", "Toblerone Milk Chocolate", "100 g", "120.00"),
                product("084", "Beverages", "Coca-Cola Original", "1.5 L", "75.00"),
                product("085", "Beverages", "Sprite", "1.5 L", "75.00"),
                product("086", "Beverages", "Royal Tru Orange", "1.5 L", "75.00"),
                product("087", "Beverages", "C2 Apple Green Tea", "1 L", "45.00"),
                product("088", "Beverages", "Nescafe Classic Coffee Refill", "100 g", "90.00"),
                product("089", "Beverages", "Kopiko Blanca (10 pcs)", "30 g", "80.00"),
                product("090", "Beverages", "Nestle Milo Chocolate Powder", "300 g", "110.00"),
                product("091", "Beverages", "Nature's Spring Purified Water", "6 L", "85.00"),
                product("092", "Beverages", "Wilkins Distilled Water", "6 L", "110.00"),
                product("093", "Personal & Household", "Safeguard Pure White Bar Soap", "130 g", "55.00"),
                product("094", "Personal & Household", "Dove White Beauty Bar", "100 g", "65.00"),
                product("095", "Personal & Household", "Sunsilk Strong & Long Shampoo", "170 ml", "110.00"),
                product("096", "Personal & Household", "Head & Shoulders Cool Menthol", "170 ml", "145.00"),
                product("097", "Personal & Household", "Colgate Cavity Protection Toothpaste", "145 ml", "85.00"),
                product("098", "Personal & Household", "Ariel Powder Detergent Sunrise Fresh", "1 kg", "185.00"),
                product("099", "Personal & Household", "Surf Powder Detergent Cherry Blossom", "1 kg", "130.00"),
                product("100", "Personal & Household", "Joy Dishwashing Liquid Lemon", "1.05 L", "165.00")
        );
    }

    private Product product(String barcodeId, String category, String name, String sizeWeight, String price) {
        return new Product(
                barcodeId,
                category,
                name,
                sizeWeight,
                new BigDecimal(price),
                DEFAULT_STOCK_QUANTITY
        );
    }

    private Product toProduct(ResultSet resultSet) throws SQLException {
        return new Product(
                resultSet.getString("Barcode_ID"),
                resultSet.getString("Category"),
                resultSet.getString("Name"),
                resultSet.getString("Size_Weight"),
                new BigDecimal(resultSet.getString("Price")),
                resultSet.getInt("Stock_Quantity")
        );
    }

    private Employee toEmployee(ResultSet resultSet) throws SQLException {
        return new Employee(
                resultSet.getInt("Employee_ID"),
                resultSet.getString("Name"),
                resultSet.getString("Created_At")
        );
    }

    private TransactionSummary toTransactionSummary(ResultSet resultSet) throws SQLException {
        return new TransactionSummary(
                resultSet.getLong("Transaction_ID"),
                resultSet.getInt("Employee_ID"),
                resultSet.getString("Cashier_Name"),
                resultSet.getString("Transaction_Time"),
                new BigDecimal(resultSet.getString("Vatable_Sales")),
                new BigDecimal(resultSet.getString("Vat")),
                new BigDecimal(resultSet.getString("Total")),
                new BigDecimal(resultSet.getString("Received_Amount")),
                new BigDecimal(resultSet.getString("Change_Amount"))
        );
    }

    private TransactionLine toTransactionLine(ResultSet resultSet) throws SQLException {
        return new TransactionLine(
                resultSet.getString("Barcode_ID"),
                resultSet.getString("Product_Name"),
                resultSet.getString("Category"),
                resultSet.getString("Size_Weight"),
                new BigDecimal(resultSet.getString("Unit_Price")),
                resultSet.getInt("Quantity"),
                new BigDecimal(resultSet.getString("Line_Total"))
        );
    }

    private String normalizeEmployeeName(String name) throws SQLException {
        String normalizedName = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (normalizedName.length() < 2) {
            throw new SQLException("Employee name must be at least 2 characters.");
        }
        return normalizedName;
    }

    private void createDatabaseDirectory() throws SQLException {
        Path parent = databaseFile.getParent();
        if (parent == null) {
            return;
        }

        try {
            Files.createDirectories(parent);
        } catch (IOException exception) {
            throw new SQLException("Unable to create database directory: " + parent, exception);
        }
    }
}
