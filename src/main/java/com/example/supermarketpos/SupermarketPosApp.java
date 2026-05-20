package com.example.supermarketpos;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.oned.Code128Writer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.print.PrinterJob;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.converter.IntegerStringConverter;

import javax.imageio.ImageIO;
import java.awt.Desktop;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.text.NumberFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Currency;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

public final class SupermarketPosApp extends Application {
    private static final String ADMIN_PASSCODE = "1234";
    private static final String ALL_CATEGORIES = "All Categories";
    private static final Path BARCODE_REPOSITORY = Path.of("data", "barcodes");
    private static final Path PRODUCT_IMAGE_REPOSITORY = Path.of("data", "product-images");
    private static final BigDecimal VAT_RATE = new BigDecimal("0.12");
    private static final BigDecimal VAT_DIVISOR = BigDecimal.ONE.add(VAT_RATE);

    private final ObservableList<CartItem> cartItems = FXCollections.observableArrayList();
    private final ObservableList<Product> productCatalog = FXCollections.observableArrayList();
    private final FilteredList<Product> filteredProducts = new FilteredList<>(productCatalog, product -> true);
    private final NumberFormat currencyFormat = createCurrencyFormat();

    private DatabaseHelper databaseHelper;
    private Employee currentEmployee;
    private TableView<CartItem> cartTable;
    private TableView<Product> productTable;
    private ComboBox<String> categoryFilter;
    private TextField productSearchField;
    private Spinner<Integer> pickerQuantitySpinner;
    private Spinner<Integer> barcodeQuantitySpinner;
    private TextField barcodeField;
    private Label vatableSalesValue;
    private Label vatValue;
    private Label totalValue;
    private Label statusValue;
    private Label cashierValue;
    private Label cartSummaryValue;

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage primaryStage) throws Exception {
        databaseHelper = new DatabaseHelper(Path.of("data", "supermarket-pos.db"));
        databaseHelper.initialize();
        loadProductCatalog();
        ensureBarcodeRepository();
        ensureProductImageRepository();

        Optional<Employee> maybeCashier = requestCashierOnDuty();
        if (maybeCashier.isEmpty()) {
            Platform.exit();
            return;
        }
        currentEmployee = maybeCashier.get();

        BorderPane root = new BorderPane();
        root.getStyleClass().add("app-shell");
        root.setTop(createHeader());
        root.setCenter(createCartArea());
        root.setRight(createCashierPanel(primaryStage));

        Scene scene = new Scene(root, 1280, 760);
        scene.getStylesheets().add(getClass().getResource("/styles.css").toExternalForm());

        primaryStage.setTitle("Supermarket POS");
        primaryStage.setMinWidth(1100);
        primaryStage.setMinHeight(700);
        primaryStage.setScene(scene);
        primaryStage.show();

        refreshCategoryFilterOptions();
        updateProductFilter();
        barcodeField.requestFocus();
        updateTotals();
        updateStatus("Cashier on duty: " + currentEmployee.name()
                + ". Database ready: " + databaseHelper.getDatabaseFile()
                + ". Barcode images: " + BARCODE_REPOSITORY.toAbsolutePath().normalize());
    }

    private BorderPane createHeader() {
        Label title = new Label("Delta Super Mart Cashier");
        title.getStyleClass().add("app-title");

        Label subtitle = new Label("Super POS v1.2");
        subtitle.getStyleClass().add("app-subtitle");

        VBox titleBlock = new VBox(4, title, subtitle);
        titleBlock.setAlignment(Pos.CENTER_LEFT);

        ImageView logo = new ImageView(new Image(
                getClass().getResource("/delta-logo.png").toExternalForm(),
                82,
                82,
                true,
                true
        ));
        logo.setPreserveRatio(true);
        logo.setSmooth(true);
        logo.getStyleClass().add("delta-logo-icon");

        HBox logoBox = new HBox(logo);
        logoBox.setAlignment(Pos.TOP_RIGHT);

        BorderPane header = new BorderPane();
        header.setLeft(titleBlock);
        header.setRight(logoBox);
        header.setPadding(new Insets(22, 26, 18, 26));
        header.getStyleClass().add("header");
        return header;
    }

    private VBox createCartArea() {
        Label title = new Label("Current Cart");
        title.getStyleClass().add("workspace-title");

        cartSummaryValue = new Label("0 items");
        cartSummaryValue.getStyleClass().add("workspace-meta");

        HBox titleBar = new HBox(12, title, spacer(), cartSummaryValue);
        titleBar.setAlignment(Pos.CENTER_LEFT);
        titleBar.getStyleClass().add("cart-title-bar");

        VBox cartArea = new VBox(14, titleBar, createCartTable());
        cartArea.setPadding(new Insets(22, 18, 24, 26));
        cartArea.getStyleClass().add("cart-area");
        VBox.setVgrow(cartTable, Priority.ALWAYS);
        return cartArea;
    }

    private TableView<CartItem> createCartTable() {
        cartTable = new TableView<>(cartItems);
        cartTable.setEditable(true);
        cartTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        cartTable.setPlaceholder(new Label("No items in cart"));
        cartTable.getStyleClass().add("cart-table");

        TableColumn<CartItem, String> barcodeColumn = new TableColumn<>("Item ID");
        barcodeColumn.setCellValueFactory(new PropertyValueFactory<>("barcodeId"));
        barcodeColumn.setMaxWidth(95);

        TableColumn<CartItem, String> categoryColumn = new TableColumn<>("Category");
        categoryColumn.setCellValueFactory(new PropertyValueFactory<>("category"));
        categoryColumn.setMinWidth(145);

        TableColumn<CartItem, String> nameColumn = new TableColumn<>("Item");
        nameColumn.setCellValueFactory(new PropertyValueFactory<>("name"));
        nameColumn.setMinWidth(260);

        TableColumn<CartItem, String> sizeColumn = new TableColumn<>("Size");
        sizeColumn.setCellValueFactory(new PropertyValueFactory<>("sizeWeight"));
        sizeColumn.setMaxWidth(110);

        TableColumn<CartItem, BigDecimal> priceColumn = new TableColumn<>("Unit Price");
        priceColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().getUnitPrice()));
        priceColumn.setCellFactory(column -> currencyCell());
        priceColumn.setMaxWidth(130);

        TableColumn<CartItem, Integer> quantityColumn = new TableColumn<>("Qty");
        quantityColumn.setCellValueFactory(cell -> cell.getValue().quantityProperty().asObject());
        quantityColumn.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        quantityColumn.setOnEditCommit(event -> updateCartQuantity(event.getRowValue(), event.getNewValue()));
        quantityColumn.setEditable(true);
        quantityColumn.setMaxWidth(75);

        TableColumn<CartItem, BigDecimal> totalColumn = new TableColumn<>("Line Total");
        totalColumn.setCellValueFactory(cell -> Bindings.createObjectBinding(
                cell.getValue()::getLineTotal,
                cell.getValue().quantityProperty()));
        totalColumn.setCellFactory(column -> currencyCell());
        totalColumn.setMaxWidth(145);

        cartTable.getColumns().addAll(
                barcodeColumn,
                categoryColumn,
                nameColumn,
                sizeColumn,
                priceColumn,
                quantityColumn,
                totalColumn);
        return cartTable;
    }

    private ScrollPane createCashierPanel(Stage primaryStage) {
        cashierValue = new Label(currentEmployee == null ? "No cashier selected" : currentEmployee.name());
        cashierValue.getStyleClass().add("cashier-name");
        cashierValue.setWrapText(true);

        VBox cashierPanel = new VBox(4, sectionTitle("Cashier On Duty"), cashierValue);
        cashierPanel.getStyleClass().addAll("panel", "cashier-panel");

        productSearchField = new TextField();
        productSearchField.setPromptText("Search item, category, size, ID");
        productSearchField.textProperty().addListener((observable, oldValue, newValue) -> updateProductFilter());

        categoryFilter = new ComboBox<>();
        categoryFilter.setMaxWidth(Double.MAX_VALUE);
        categoryFilter.valueProperty().addListener((observable, oldValue, newValue) -> updateProductFilter());

        productTable = createProductTable(filteredProducts);
        productTable.setPrefHeight(260);
        productTable.setRowFactory(table -> {
            TableRow<Product> row = new TableRow<>();
            row.setOnMouseClicked(event -> {
                if (!row.isEmpty()
                        && event.getButton() == MouseButton.PRIMARY
                        && event.getClickCount() == 2) {
                    addProduct(row.getItem(), pickerQuantitySpinner.getValue());
                }
            });
            return row;
        });

        pickerQuantitySpinner = integerSpinner(1, 999, 1);
        pickerQuantitySpinner.setMaxWidth(94);

        Button addSelectedButton = new Button("Add Selected Product");
        addSelectedButton.getStyleClass().add("primary-button");
        addSelectedButton.setMaxWidth(Double.MAX_VALUE);
        addSelectedButton.setOnAction(event -> addSelectedProduct());

        Button imageCatalogButton = new Button("Image Catalog");
        imageCatalogButton.setMaxWidth(Double.MAX_VALUE);
        imageCatalogButton.setOnAction(event -> showProductImageCatalog(primaryStage));

        HBox pickerActions = new HBox(10, quantityControl("Qty", pickerQuantitySpinner), addSelectedButton);
        HBox.setHgrow(addSelectedButton, Priority.ALWAYS);

        VBox pickerPanel = new VBox(10,
                sectionTitle("Browse Items"),
                productSearchField,
                categoryFilter,
                productTable,
                pickerActions,
                imageCatalogButton);
        pickerPanel.getStyleClass().addAll("panel", "browse-panel");

        barcodeField = new TextField();
        barcodeField.setPromptText("Enter item ID or scanned barcode");
        barcodeField.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER) {
                addProductFromEntry();
            }
        });

        barcodeQuantitySpinner = integerSpinner(1, 999, 1);
        barcodeQuantitySpinner.setMaxWidth(94);

        Button addButton = new Button("Add Item ID");
        addButton.getStyleClass().add("primary-button");
        addButton.setMaxWidth(Double.MAX_VALUE);
        addButton.setOnAction(event -> addProductFromEntry());

        HBox barcodeActions = new HBox(10, quantityControl("Qty", barcodeQuantitySpinner), addButton);
        HBox.setHgrow(addButton, Priority.ALWAYS);

        Button loadBarcodeImageButton = new Button("Load Barcode Image");
        loadBarcodeImageButton.setMaxWidth(Double.MAX_VALUE);
        loadBarcodeImageButton.setOnAction(event -> loadBarcodeImage(primaryStage));

        Button openBarcodeFolderButton = new Button("Open Barcode Folder");
        openBarcodeFolderButton.setMaxWidth(Double.MAX_VALUE);
        openBarcodeFolderButton.setOnAction(event -> openBarcodeRepository());

        HBox barcodeImageActions = new HBox(10, loadBarcodeImageButton, openBarcodeFolderButton);
        HBox.setHgrow(loadBarcodeImageButton, Priority.ALWAYS);
        HBox.setHgrow(openBarcodeFolderButton, Priority.ALWAYS);

        Button removeButton = new Button("Remove Selected");
        removeButton.getStyleClass().add("secondary-button");
        removeButton.setMaxWidth(Double.MAX_VALUE);
        removeButton.setOnAction(event -> removeSelectedItem());

        Button clearButton = new Button("Clear Cart");
        clearButton.getStyleClass().add("secondary-button");
        clearButton.setMaxWidth(Double.MAX_VALUE);
        clearButton.setOnAction(event -> {
            cartItems.clear();
            updateTotals();
            updateStatus("Cart cleared.");
        });

        VBox entryPanel = new VBox(10,
                sectionTitle("Manual Entry"),
                barcodeField,
                barcodeActions,
                barcodeImageActions,
                new HBox(10, removeButton, clearButton));
        entryPanel.getStyleClass().addAll("panel", "entry-panel");

        Button adminButton = new Button("Admin Console");
        adminButton.getStyleClass().add("secondary-button");
        adminButton.setMaxWidth(Double.MAX_VALUE);
        adminButton.setOnAction(event -> requestAdminAccess(primaryStage));

        VBox adminPanel = new VBox(10, sectionTitle("Admin"), adminButton);
        adminPanel.getStyleClass().addAll("panel", "admin-panel");

        Button checkoutButton = new Button("Checkout");
        checkoutButton.getStyleClass().add("checkout-button");
        checkoutButton.setMaxWidth(Double.MAX_VALUE);
        checkoutButton.setOnAction(event -> checkout());

        vatableSalesValue = totalLabel();
        vatValue = totalLabel();
        totalValue = totalLabel();
        totalValue.getStyleClass().add("grand-total");

        GridPane totalsGrid = new GridPane();
        totalsGrid.getStyleClass().add("totals-grid");
        totalsGrid.setHgap(18);
        totalsGrid.setVgap(12);
        totalsGrid.addRow(0, new Label("VATable Sales"), vatableSalesValue);
        totalsGrid.addRow(1, new Label("VAT (12% included)"), vatValue);
        totalsGrid.addRow(2, new Label("Total"), totalValue);
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setHgrow(Priority.ALWAYS);
        ColumnConstraints valueColumn = new ColumnConstraints();
        valueColumn.setHalignment(javafx.geometry.HPos.RIGHT);
        totalsGrid.getColumnConstraints().addAll(labelColumn, valueColumn);

        VBox totalsPanel = new VBox(14, sectionTitle("Receipt Total"), totalsGrid, checkoutButton);
        totalsPanel.getStyleClass().addAll("panel", "totals-panel");

        statusValue = new Label();
        statusValue.getStyleClass().add("status-text");
        statusValue.setWrapText(true);

        VBox statusPanel = new VBox(8, sectionTitle("Status"), statusValue);
        statusPanel.getStyleClass().addAll("panel", "status-panel");

        VBox sidePanelContent = new VBox(12, cashierPanel, pickerPanel, entryPanel, adminPanel, totalsPanel, statusPanel);
        sidePanelContent.setPadding(new Insets(22, 26, 24, 22));
        sidePanelContent.getStyleClass().add("side-panel");

        ScrollPane sidePanel = new ScrollPane(sidePanelContent);
        sidePanel.setFitToWidth(true);
        sidePanel.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sidePanel.setPrefWidth(500);
        sidePanel.getStyleClass().add("side-panel-scroll");

        return sidePanel;
    }

    private Region spacer() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    private TableView<Product> createProductTable(ObservableList<Product> source) {
        TableView<Product> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No products found"));
        table.getStyleClass().add("inventory-table");

        SortedList<Product> sortedProducts = new SortedList<>(source);
        sortedProducts.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sortedProducts);

        TableColumn<Product, String> idColumn = new TableColumn<>("ID");
        idColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().barcodeId()));
        idColumn.setMinWidth(54);
        idColumn.setPrefWidth(60);
        idColumn.setMaxWidth(68);

        TableColumn<Product, String> nameColumn = new TableColumn<>("Product");
        nameColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(
                cell.getValue().name() + " / " + cell.getValue().sizeWeight()));
        nameColumn.setMinWidth(155);
        nameColumn.setPrefWidth(185);

        TableColumn<Product, BigDecimal> priceColumn = new TableColumn<>("Price");
        priceColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().price()));
        priceColumn.setCellFactory(column -> currencyCell());
        priceColumn.setMinWidth(88);
        priceColumn.setPrefWidth(98);
        priceColumn.setMaxWidth(115);

        TableColumn<Product, Integer> stockColumn = new TableColumn<>("Stock");
        stockColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().stockQuantity()));
        stockColumn.setMinWidth(58);
        stockColumn.setPrefWidth(66);
        stockColumn.setMaxWidth(76);

        table.getColumns().addAll(idColumn, nameColumn, priceColumn, stockColumn);
        table.getSortOrder().setAll(idColumn);
        return table;
    }

    private Optional<Employee> requestCashierOnDuty() {
        Dialog<Employee> dialog = new Dialog<>();
        dialog.setTitle("Cashier On Duty");

        ButtonType startButtonType = new ButtonType("Start Shift", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(startButtonType, ButtonType.CANCEL);

        ComboBox<Employee> employeeCombo = new ComboBox<>();
        employeeCombo.setMaxWidth(Double.MAX_VALUE);
        employeeCombo.setPromptText("Choose cashier");

        TextField employeeNameField = new TextField();
        employeeNameField.setPromptText("New employee name");

        Label messageLabel = new Label();
        messageLabel.getStyleClass().add("status-text");
        messageLabel.setWrapText(true);

        Button registerButton = new Button("Register Employee");
        registerButton.setMaxWidth(Double.MAX_VALUE);
        registerButton.setOnAction(event -> {
            try {
                Employee employee = databaseHelper.registerEmployee(employeeNameField.getText());
                employeeCombo.setItems(FXCollections.observableArrayList(databaseHelper.listEmployees()));
                employeeCombo.setValue(employee);
                employeeNameField.clear();
                messageLabel.setText("Registered and selected " + employee.name() + ".");
            } catch (SQLException exception) {
                messageLabel.setText(exception.getMessage());
            }
        });

        try {
            employeeCombo.setItems(FXCollections.observableArrayList(databaseHelper.listEmployees()));
        } catch (SQLException exception) {
            messageLabel.setText("Could not load employees: " + exception.getMessage());
        }

        GridPane content = new GridPane();
        content.setHgap(12);
        content.setVgap(10);
        content.setPadding(new Insets(12));
        content.addRow(0, new Label("Existing Cashier"), employeeCombo);
        content.addRow(1, new Label("Register Cashier"), employeeNameField);
        content.add(registerButton, 1, 2);
        content.add(messageLabel, 0, 3, 2, 1);
        ColumnConstraints labelColumn = new ColumnConstraints();
        labelColumn.setMinWidth(130);
        ColumnConstraints inputColumn = new ColumnConstraints();
        inputColumn.setHgrow(Priority.ALWAYS);
        content.getColumnConstraints().addAll(labelColumn, inputColumn);

        dialog.getDialogPane().setContent(content);

        Button startButton = (Button) dialog.getDialogPane().lookupButton(startButtonType);
        startButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (employeeCombo.getValue() == null) {
                messageLabel.setText("Select or register a cashier before opening the POS.");
                event.consume();
            }
        });

        dialog.setResultConverter(button -> button == startButtonType ? employeeCombo.getValue() : null);
        return dialog.showAndWait();
    }

    private void requestAdminAccess(Stage owner) {
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Admin Access");
        dialog.initOwner(owner);

        ButtonType unlockButton = new ButtonType("Unlock", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(unlockButton, ButtonType.CANCEL);

        PasswordField passcodeField = new PasswordField();
        passcodeField.setPromptText("4-digit passcode");
        passcodeField.setMaxWidth(Double.MAX_VALUE);

        VBox content = new VBox(10, new Label("Enter admin passcode"), passcodeField);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);
        dialog.setResultConverter(button -> button == unlockButton ? passcodeField.getText() : null);

        Optional<String> maybePasscode = dialog.showAndWait();
        if (maybePasscode.isEmpty()) {
            return;
        }

        if (!ADMIN_PASSCODE.equals(maybePasscode.get())) {
            showError("Access Denied", "Invalid admin passcode.");
            return;
        }

        showAdminInventory(owner);
    }

    private void showAdminInventory(Stage owner) {
        Stage dialog = new Stage();
        dialog.setTitle("Admin Console");
        dialog.initOwner(owner);
        dialog.initModality(Modality.APPLICATION_MODAL);

        TabPane tabPane = new TabPane(
                createInventoryAdminTab(),
                createEmployeesAdminTab(),
                createTransactionsAdminTab()
        );
        tabPane.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        BorderPane root = new BorderPane(tabPane);
        root.setPadding(new Insets(18));
        root.getStyleClass().add("app-shell");

        Scene scene = new Scene(root, 980, 640);
        scene.getStylesheets().add(getClass().getResource("/styles.css").toExternalForm());
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    private Tab createInventoryAdminTab() {
        TableView<Product> adminTable = createProductTable(productCatalog);
        adminTable.setPrefHeight(420);

        TextField priceField = new TextField();
        priceField.setPromptText("New PHP price");

        Spinner<Integer> restockSpinner = integerSpinner(1, 10_000, 10);

        adminTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, product) -> {
            if (product != null) {
                priceField.setText(product.price().setScale(2, RoundingMode.HALF_UP).toPlainString());
            }
        });

        Button restockButton = new Button("Restock");
        restockButton.setMaxWidth(Double.MAX_VALUE);
        restockButton.setOnAction(event -> {
            Product selected = adminTable.getSelectionModel().getSelectedItem();
            if (selected == null) {
                showError("No Product Selected", "Select a product to restock.");
                return;
            }

            try {
                databaseHelper.restockProduct(selected.barcodeId(), restockSpinner.getValue());
                reloadCatalogAndSelect(adminTable, selected.barcodeId());
                updateStatus("Restocked " + selected.name() + " by " + restockSpinner.getValue() + " units.");
            } catch (SQLException exception) {
                showError("Restock Failed", exception.getMessage());
            }
        });

        Button updatePriceButton = new Button("Update Price");
        updatePriceButton.setMaxWidth(Double.MAX_VALUE);
        updatePriceButton.setOnAction(event -> {
            Product selected = adminTable.getSelectionModel().getSelectedItem();
            if (selected == null) {
                showError("No Product Selected", "Select a product to update.");
                return;
            }

            try {
                BigDecimal newPrice = parsePrice(priceField.getText());
                databaseHelper.updateProductPrice(selected.barcodeId(), newPrice);
                reloadCatalogAndSelect(adminTable, selected.barcodeId());
                updateStatus("Updated price for " + selected.name() + " to " + currencyFormat.format(newPrice) + ".");
            } catch (IllegalArgumentException | SQLException exception) {
                showError("Price Update Failed", exception.getMessage());
            }
        });

        GridPane editGrid = new GridPane();
        editGrid.setHgap(12);
        editGrid.setVgap(10);
        editGrid.addRow(0, new Label("Add Stock"), restockSpinner, restockButton);
        editGrid.addRow(1, new Label("Price"), priceField, updatePriceButton);
        ColumnConstraints editLabelColumn = new ColumnConstraints();
        ColumnConstraints editInputColumn = new ColumnConstraints();
        editInputColumn.setHgrow(Priority.ALWAYS);
        ColumnConstraints editButtonColumn = new ColumnConstraints();
        editButtonColumn.setMinWidth(140);
        editGrid.getColumnConstraints().addAll(editLabelColumn, editInputColumn, editButtonColumn);

        VBox root = new VBox(14, adminTable, editGrid);
        root.setPadding(new Insets(18));
        return new Tab("Inventory", root);
    }

    private Tab createEmployeesAdminTab() {
        TableView<EmployeeSalesSummary> employeesTable = new TableView<>();
        employeesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        employeesTable.setPlaceholder(new Label("No employees registered yet"));

        TableColumn<EmployeeSalesSummary, String> nameColumn = new TableColumn<>("Employee");
        nameColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().employee().name()));
        nameColumn.setMinWidth(220);

        TableColumn<EmployeeSalesSummary, String> createdColumn = new TableColumn<>("Registered");
        createdColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().employee().createdAt()));
        createdColumn.setMinWidth(160);

        TableColumn<EmployeeSalesSummary, Integer> countColumn = new TableColumn<>("Transactions");
        countColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().transactionCount()));
        countColumn.setMaxWidth(120);

        TableColumn<EmployeeSalesSummary, BigDecimal> salesColumn = new TableColumn<>("Total Sales");
        salesColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().totalSales()));
        salesColumn.setCellFactory(column -> currencyCell());
        salesColumn.setMaxWidth(160);

        employeesTable.getColumns().addAll(nameColumn, createdColumn, countColumn, salesColumn);

        Button refreshButton = new Button("Refresh Employees");
        refreshButton.setOnAction(event -> refreshEmployeeSummary(employeesTable));
        refreshEmployeeSummary(employeesTable);

        VBox root = new VBox(14, employeesTable, refreshButton);
        root.setPadding(new Insets(18));
        return new Tab("Employees", root);
    }

    private Tab createTransactionsAdminTab() {
        ComboBox<Employee> cashierFilter = new ComboBox<>();
        cashierFilter.setMaxWidth(260);

        TableView<TransactionSummary> transactionsTable = new TableView<>();
        transactionsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        transactionsTable.setPlaceholder(new Label("No transactions recorded yet"));

        TableColumn<TransactionSummary, Long> idColumn = new TableColumn<>("Receipt #");
        idColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().id()));
        idColumn.setMaxWidth(100);

        TableColumn<TransactionSummary, String> cashierColumn = new TableColumn<>("Cashier");
        cashierColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().cashierName()));
        cashierColumn.setMinWidth(160);

        TableColumn<TransactionSummary, String> timeColumn = new TableColumn<>("Time");
        timeColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().transactionTime()));
        timeColumn.setMinWidth(170);

        TableColumn<TransactionSummary, BigDecimal> totalColumn = new TableColumn<>("Total");
        totalColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().total()));
        totalColumn.setCellFactory(column -> currencyCell());
        totalColumn.setMaxWidth(130);

        TableColumn<TransactionSummary, BigDecimal> receivedColumn = new TableColumn<>("Received");
        receivedColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().receivedAmount()));
        receivedColumn.setCellFactory(column -> currencyCell());
        receivedColumn.setMaxWidth(130);

        TableColumn<TransactionSummary, BigDecimal> changeColumn = new TableColumn<>("Change");
        changeColumn.setCellValueFactory(cell -> new ReadOnlyObjectWrapper<>(cell.getValue().changeAmount()));
        changeColumn.setCellFactory(column -> currencyCell());
        changeColumn.setMaxWidth(130);

        transactionsTable.getColumns().addAll(
                idColumn,
                cashierColumn,
                timeColumn,
                totalColumn,
                receivedColumn,
                changeColumn
        );

        TextArea detailsArea = new TextArea();
        detailsArea.setEditable(false);
        detailsArea.setWrapText(false);
        detailsArea.setFont(Font.font("Menlo", 12));
        detailsArea.setPrefRowCount(9);
        detailsArea.setPromptText("Select a transaction to view line items");

        transactionsTable.getSelectionModel().selectedItemProperty().addListener((observable, oldValue, transaction) -> {
            if (transaction == null) {
                detailsArea.clear();
                return;
            }
            detailsArea.setText(buildTransactionDetails(transaction));
        });

        Button refreshButton = new Button("Refresh Transactions");
        refreshButton.setOnAction(event -> refreshTransactions(cashierFilter, transactionsTable, detailsArea));

        cashierFilter.valueProperty().addListener((observable, oldValue, newValue) ->
                refreshTransactions(cashierFilter, transactionsTable, detailsArea));

        HBox controls = new HBox(10, new Label("Cashier"), cashierFilter, refreshButton);
        controls.setAlignment(Pos.CENTER_LEFT);

        VBox root = new VBox(14, controls, transactionsTable, detailsArea);
        root.setPadding(new Insets(18));
        refreshCashierFilter(cashierFilter);
        refreshTransactions(cashierFilter, transactionsTable, detailsArea);

        return new Tab("Transactions", root);
    }

    private void refreshEmployeeSummary(TableView<EmployeeSalesSummary> employeesTable) {
        try {
            employeesTable.setItems(FXCollections.observableArrayList(databaseHelper.listEmployeeSalesSummaries()));
        } catch (SQLException exception) {
            showError("Employee Report Failed", exception.getMessage());
        }
    }

    private void refreshCashierFilter(ComboBox<Employee> cashierFilter) {
        try {
            List<Employee> employees = new ArrayList<>();
            employees.add(new Employee(0, "All Employees", ""));
            employees.addAll(databaseHelper.listEmployees());
            Employee selected = cashierFilter.getValue();
            cashierFilter.setItems(FXCollections.observableArrayList(employees));
            if (selected != null) {
                employees.stream()
                        .filter(employee -> employee.id() == selected.id())
                        .findFirst()
                        .ifPresentOrElse(cashierFilter::setValue, () -> cashierFilter.setValue(employees.get(0)));
            } else {
                cashierFilter.setValue(employees.get(0));
            }
        } catch (SQLException exception) {
            showError("Cashier Filter Failed", exception.getMessage());
        }
    }

    private void refreshTransactions(
            ComboBox<Employee> cashierFilter,
            TableView<TransactionSummary> transactionsTable,
            TextArea detailsArea
    ) {
        try {
            Employee selected = cashierFilter.getValue();
            Optional<Integer> employeeId = selected == null || selected.id() == 0
                    ? Optional.empty()
                    : Optional.of(selected.id());
            transactionsTable.setItems(FXCollections.observableArrayList(databaseHelper.listTransactions(employeeId)));
            detailsArea.clear();
        } catch (SQLException exception) {
            showError("Transaction Report Failed", exception.getMessage());
        }
    }

    private String buildTransactionDetails(TransactionSummary transaction) {
        StringBuilder details = new StringBuilder();
        details.append("Receipt #").append(transaction.id())
                .append(" | Cashier: ").append(transaction.cashierName())
                .append(" | ").append(transaction.transactionTime())
                .append("\n");
        details.append("============================================================\n");
        details.append(String.format("%-5s %-26s %4s %10s %10s%n", "ID", "Item", "Qty", "Unit", "Total"));
        details.append("------------------------------------------------------------\n");

        try {
            for (TransactionLine line : databaseHelper.listTransactionLines(transaction.id())) {
                String name = line.productName();
                if (name.length() > 26) {
                    name = name.substring(0, 26);
                }
                details.append(String.format(
                        "%-5s %-26s %4d %10s %10s%n",
                        line.barcodeId(),
                        name,
                        line.quantity(),
                        currencyFormat.format(line.unitPrice()),
                        currencyFormat.format(line.lineTotal())
                ));
            }
        } catch (SQLException exception) {
            details.append("Could not load line items: ").append(exception.getMessage()).append("\n");
        }

        details.append("------------------------------------------------------------\n");
        details.append(String.format("%-47s %10s%n", "VATable Sales", currencyFormat.format(transaction.vatableSales())));
        details.append(String.format("%-47s %10s%n", "VAT 12% included", currencyFormat.format(transaction.vat())));
        details.append(String.format("%-47s %10s%n", "TOTAL", currencyFormat.format(transaction.total())));
        details.append(String.format("%-47s %10s%n", "Received", currencyFormat.format(transaction.receivedAmount())));
        details.append(String.format("%-47s %10s%n", "Change", currencyFormat.format(transaction.changeAmount())));
        return details.toString();
    }

    private <T> TableCell<T, BigDecimal> currencyCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty || value == null ? null : currencyFormat.format(value));
            }
        };
    }

    private Label sectionTitle(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    private Label totalLabel() {
        Label label = new Label(currencyFormat.format(BigDecimal.ZERO));
        label.setAlignment(Pos.CENTER_RIGHT);
        label.setMaxWidth(Double.MAX_VALUE);
        return label;
    }

    private HBox quantityControl(String labelText, Spinner<Integer> spinner) {
        Label label = new Label(labelText);
        HBox control = new HBox(6, label, spinner);
        control.setAlignment(Pos.CENTER_LEFT);
        return control;
    }

    private Spinner<Integer> integerSpinner(int min, int max, int initialValue) {
        Spinner<Integer> spinner = new Spinner<>();
        spinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(min, max, initialValue));
        spinner.setEditable(true);
        return spinner;
    }

    private void ensureProductImageRepository() throws IOException {
        Files.createDirectories(PRODUCT_IMAGE_REPOSITORY);

        for (Product product : productCatalog) {
            Path outputPath = productImagePath(product);
            if (!Files.exists(outputPath)) {
                createProductImage(product, outputPath);
            }
        }
    }

    private Path productImagePath(Product product) {
        return PRODUCT_IMAGE_REPOSITORY.resolve(product.barcodeId() + "-" + safeFilename(product.name()) + ".png");
    }

    private void createProductImage(Product product, Path outputPath) throws IOException {
        int width = 360;
        int height = 240;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        Color accent = categoryColor(product.category());
        graphics.setColor(new Color(250, 252, 255));
        graphics.fillRect(0, 0, width, height);
        graphics.setColor(accent);
        graphics.fillRoundRect(18, 18, width - 36, 56, 18, 18);
        graphics.setColor(new Color(24, 38, 55));
        graphics.fillRoundRect(28, 90, width - 56, 110, 22, 22);
        graphics.setColor(new Color(255, 255, 255, 38));
        graphics.fillOval(width - 118, 102, 70, 70);

        graphics.setColor(Color.WHITE);
        graphics.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 20));
        drawCentered(graphics, product.category(), 18, 18, width - 36, 56);

        graphics.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 24));
        drawWrappedCentered(graphics, product.name(), 42, 106, width - 84, 56);

        graphics.setFont(new java.awt.Font("SansSerif", java.awt.Font.PLAIN, 17));
        drawCentered(graphics, product.sizeWeight(), 42, 166, width - 84, 24);

        graphics.setColor(accent);
        graphics.setFont(new java.awt.Font("SansSerif", java.awt.Font.BOLD, 18));
        graphics.drawString(product.barcodeId(), 24, height - 22);
        graphics.drawString(currencyFormat.format(product.price()), width - 118, height - 22);
        graphics.dispose();

        ImageIO.write(image, "PNG", outputPath.toFile());
    }

    private Color categoryColor(String category) {
        return switch (category) {
            case "Rice & Grains" -> new Color(45, 95, 145);
            case "Canned Goods" -> new Color(170, 67, 58);
            case "Noodles & Instant Meals" -> new Color(201, 122, 42);
            case "Condiments & Sauces" -> new Color(132, 84, 166);
            case "Dairy & Eggs" -> new Color(30, 132, 127);
            case "Meat & Seafood" -> new Color(177, 50, 92);
            case "Fresh Produce" -> new Color(62, 142, 69);
            case "Snacks & Sweets" -> new Color(181, 88, 132);
            case "Beverages" -> new Color(44, 117, 190);
            case "Personal & Household" -> new Color(87, 103, 122);
            default -> new Color(70, 87, 108);
        };
    }

    private void drawCentered(Graphics2D graphics, String text, int x, int y, int width, int height) {
        FontMetrics metrics = graphics.getFontMetrics();
        int textX = x + Math.max(0, (width - metrics.stringWidth(text)) / 2);
        int textY = y + ((height - metrics.getHeight()) / 2) + metrics.getAscent();
        graphics.drawString(text, textX, textY);
    }

    private void drawWrappedCentered(Graphics2D graphics, String text, int x, int y, int width, int height) {
        FontMetrics metrics = graphics.getFontMetrics();
        List<String> lines = wrapText(text, metrics, width);
        int lineHeight = metrics.getHeight();
        int totalHeight = Math.min(lines.size(), 2) * lineHeight;
        int currentY = y + Math.max(0, (height - totalHeight) / 2) + metrics.getAscent();

        for (int i = 0; i < Math.min(lines.size(), 2); i++) {
            String line = lines.get(i);
            int textX = x + Math.max(0, (width - metrics.stringWidth(line)) / 2);
            graphics.drawString(line, textX, currentY);
            currentY += lineHeight;
        }
    }

    private List<String> wrapText(String text, FontMetrics metrics, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder currentLine = new StringBuilder();

        for (String word : text.split("\\s+")) {
            String candidate = currentLine.isEmpty() ? word : currentLine + " " + word;
            if (metrics.stringWidth(candidate) <= maxWidth || currentLine.isEmpty()) {
                currentLine = new StringBuilder(candidate);
            } else {
                lines.add(currentLine.toString());
                currentLine = new StringBuilder(word);
            }
        }

        if (!currentLine.isEmpty()) {
            lines.add(currentLine.toString());
        }
        return lines;
    }

    private void showProductImageCatalog(Stage owner) {
        Stage catalogStage = new Stage();
        catalogStage.setTitle("Image Catalog");
        catalogStage.initOwner(owner);
        catalogStage.initModality(Modality.NONE);

        TextField searchField = new TextField();
        searchField.setPromptText("Search image catalog");

        ComboBox<String> imageCategoryFilter = new ComboBox<>();
        List<String> categories = new ArrayList<>();
        categories.add(ALL_CATEGORIES);
        categories.addAll(new TreeSet<>(productCatalog.stream().map(Product::category).toList()));
        imageCategoryFilter.setItems(FXCollections.observableArrayList(categories));
        imageCategoryFilter.setValue(ALL_CATEGORIES);

        Spinner<Integer> imageQuantitySpinner = integerSpinner(1, 999, 1);
        imageQuantitySpinner.setMaxWidth(94);

        TilePane tilePane = new TilePane();
        tilePane.setHgap(14);
        tilePane.setVgap(14);
        tilePane.setPadding(new Insets(16));
        tilePane.setPrefColumns(3);
        tilePane.getStyleClass().add("image-catalog-grid");

        Runnable refresh = () -> refreshImageCatalog(
                tilePane,
                searchField.getText(),
                imageCategoryFilter.getValue(),
                imageQuantitySpinner
        );
        searchField.textProperty().addListener((observable, oldValue, newValue) -> refresh.run());
        imageCategoryFilter.valueProperty().addListener((observable, oldValue, newValue) -> refresh.run());
        refresh.run();

        HBox controls = new HBox(10, searchField, imageCategoryFilter, quantityControl("Qty", imageQuantitySpinner));
        controls.setPadding(new Insets(16, 16, 0, 16));
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(searchField, Priority.ALWAYS);

        ScrollPane scrollPane = new ScrollPane(tilePane);
        scrollPane.setFitToWidth(true);

        BorderPane root = new BorderPane(scrollPane);
        root.setTop(controls);
        root.getStyleClass().add("app-shell");

        Scene scene = new Scene(root, 900, 680);
        scene.getStylesheets().add(getClass().getResource("/styles.css").toExternalForm());
        catalogStage.setScene(scene);
        catalogStage.show();
    }

    private void refreshImageCatalog(
            TilePane tilePane,
            String searchText,
            String category,
            Spinner<Integer> quantitySpinner
    ) {
        String query = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        String selectedCategory = category == null ? ALL_CATEGORIES : category;

        List<VBox> cards = productCatalog.stream()
                .filter(product -> ALL_CATEGORIES.equals(selectedCategory) || product.category().equals(selectedCategory))
                .filter(product -> query.isBlank()
                        || product.barcodeId().toLowerCase(Locale.ROOT).contains(query)
                        || product.category().toLowerCase(Locale.ROOT).contains(query)
                        || product.name().toLowerCase(Locale.ROOT).contains(query)
                        || product.sizeWeight().toLowerCase(Locale.ROOT).contains(query))
                .map(product -> createProductImageCard(product, quantitySpinner))
                .toList();

        tilePane.getChildren().setAll(cards);
    }

    private VBox createProductImageCard(Product product, Spinner<Integer> quantitySpinner) {
        ImageView imageView = new ImageView(new Image(productImagePath(product).toUri().toString(), 180, 120, true, true));
        imageView.setFitWidth(180);
        imageView.setFitHeight(120);
        imageView.setPreserveRatio(true);

        Label idLabel = new Label(product.barcodeId());
        idLabel.getStyleClass().add("image-card-id");
        Label nameLabel = new Label(product.name());
        nameLabel.setWrapText(true);
        nameLabel.getStyleClass().add("image-card-name");
        Label metaLabel = new Label(product.sizeWeight() + " • " + currencyFormat.format(product.price()));
        metaLabel.setWrapText(true);
        metaLabel.getStyleClass().add("image-card-meta");

        Button addButton = new Button("Add");
        addButton.getStyleClass().add("primary-button");
        addButton.setMaxWidth(Double.MAX_VALUE);
        addButton.setOnAction(event -> addProduct(product, quantitySpinner.getValue()));

        VBox card = new VBox(8, imageView, idLabel, nameLabel, metaLabel, addButton);
        card.setAlignment(Pos.TOP_LEFT);
        card.setPrefWidth(220);
        card.getStyleClass().add("image-card");
        card.setOnMouseClicked(event -> {
            if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
                addProduct(product, quantitySpinner.getValue());
            }
        });
        return card;
    }

    private void ensureBarcodeRepository() throws IOException, WriterException {
        Files.createDirectories(BARCODE_REPOSITORY);

        Code128Writer writer = new Code128Writer();
        for (Product product : productCatalog) {
            Path outputPath = BARCODE_REPOSITORY.resolve(product.barcodeId() + "-" + safeFilename(product.name()) + ".png");
            if (Files.exists(outputPath)) {
                continue;
            }

            BitMatrix matrix = writer.encode(product.barcodeId(), BarcodeFormat.CODE_128, 520, 160);
            MatrixToImageWriter.writeToPath(matrix, "PNG", outputPath);
        }
    }

    private String safeFilename(String value) {
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
    }

    private void loadBarcodeImage(Stage owner) {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Load Barcode Image");
        fileChooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Image Files", "*.png", "*.jpg", "*.jpeg", "*.bmp", "*.gif"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );

        File barcodeDirectory = BARCODE_REPOSITORY.toAbsolutePath().normalize().toFile();
        if (barcodeDirectory.isDirectory()) {
            fileChooser.setInitialDirectory(barcodeDirectory);
        }

        File selectedFile = fileChooser.showOpenDialog(owner);
        if (selectedFile == null) {
            return;
        }

        try {
            String decodedItemId = decodeBarcodeImage(selectedFile.toPath());
            addProductByBarcode(decodedItemId, getBarcodeEntryQuantity());
            updateStatus("Loaded barcode image for item ID " + normalizeItemId(decodedItemId) + ".");
        } catch (IOException exception) {
            showError("Barcode Image Failed", "Could not read image: " + exception.getMessage());
        } catch (NotFoundException exception) {
            showError("Barcode Not Found", "No readable barcode was found in that image.");
        }
    }

    private String decodeBarcodeImage(Path imagePath) throws IOException, NotFoundException {
        BufferedImage image = ImageIO.read(imagePath.toFile());
        if (image == null) {
            throw new IOException("Unsupported or corrupt image file.");
        }

        BinaryBitmap bitmap = new BinaryBitmap(
                new HybridBinarizer(new BufferedImageLuminanceSource(image))
        );
        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(createBarcodeDecodeHints());
        Result result = reader.decodeWithState(bitmap);
        return normalizeItemId(result.getText());
    }

    private Map<DecodeHintType, Object> createBarcodeDecodeHints() {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(
                BarcodeFormat.CODE_128,
                BarcodeFormat.CODE_39,
                BarcodeFormat.EAN_13,
                BarcodeFormat.EAN_8,
                BarcodeFormat.UPC_A,
                BarcodeFormat.UPC_E
        ));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        return hints;
    }

    private void openBarcodeRepository() {
        try {
            Files.createDirectories(BARCODE_REPOSITORY);
            if (!Desktop.isDesktopSupported()) {
                updateStatus("Barcode folder: " + BARCODE_REPOSITORY.toAbsolutePath().normalize());
                return;
            }
            Desktop.getDesktop().open(BARCODE_REPOSITORY.toAbsolutePath().normalize().toFile());
        } catch (IOException exception) {
            showError("Open Folder Failed", exception.getMessage());
        }
    }

    private void addProductFromEntry() {
        String itemId = normalizeItemId(barcodeField.getText());
        if (itemId.isBlank()) {
            updateStatus("Enter an item ID first.");
            return;
        }

        addProductByBarcode(itemId, getBarcodeEntryQuantity());
        barcodeField.clear();
        barcodeField.requestFocus();
    }

    private void addSelectedProduct() {
        Product selectedProduct = productTable.getSelectionModel().getSelectedItem();
        if (selectedProduct == null) {
            updateStatus("Select a product first.");
            return;
        }

        addProduct(selectedProduct, pickerQuantitySpinner.getValue());
        productTable.requestFocus();
    }

    private void addProductByBarcode(String barcode, int quantity) {
        try {
            String itemId = normalizeItemId(barcode);
            Optional<Product> maybeProduct = databaseHelper.findProductByBarcode(itemId);
            if (maybeProduct.isEmpty()) {
                updateStatus("No product found for item ID " + itemId + ".");
                return;
            }

            addProduct(maybeProduct.get(), quantity);
        } catch (SQLException exception) {
            showError("Database Error", exception.getMessage());
        }
    }

    private String normalizeItemId(String input) {
        String value = input == null ? "" : input.trim();
        if (value.matches("\\d{1,2}")) {
            return String.format("%03d", Integer.parseInt(value));
        }
        return value;
    }

    private int getBarcodeEntryQuantity() {
        return barcodeQuantitySpinner == null ? 1 : barcodeQuantitySpinner.getValue();
    }

    private void addProduct(Product product, int quantity) {
        if (quantity <= 0) {
            updateStatus("Quantity must be greater than zero.");
            return;
        }

        if (product.stockQuantity() <= 0) {
            updateStatus(product.name() + " is out of stock.");
            return;
        }

        CartItem existing = findCartItem(product.barcodeId());
        int alreadyInCart = existing == null ? 0 : existing.getQuantity();
        if (alreadyInCart + quantity > product.stockQuantity()) {
            updateStatus("Only " + product.stockQuantity() + " units available for " + product.name()
                    + ". Already in cart: " + alreadyInCart + ".");
            return;
        }

        if (existing != null) {
            existing.addQuantity(quantity);
        } else {
            cartItems.add(new CartItem(product, quantity));
        }

        cartTable.refresh();
        updateTotals();
        updateStatus("Added " + quantity + " x " + product.name() + ".");
    }

    private void updateCartQuantity(CartItem item, Integer newQuantity) {
        if (item == null || newQuantity == null) {
            cartTable.refresh();
            return;
        }

        if (newQuantity <= 0) {
            cartItems.remove(item);
            updateTotals();
            updateStatus("Removed " + item.getName() + ".");
            return;
        }

        int availableStock = item.getProduct().stockQuantity();
        if (newQuantity > availableStock) {
            updateStatus("Only " + availableStock + " units available for " + item.getName() + ".");
            cartTable.refresh();
            return;
        }

        item.setQuantity(newQuantity);
        cartTable.refresh();
        updateTotals();
        updateStatus("Updated " + item.getName() + " quantity to " + newQuantity + ".");
    }

    private int countCartUnits() {
        return cartItems.stream()
                .mapToInt(CartItem::getQuantity)
                .sum();
    }

    private CartItem findCartItem(String barcodeId) {
        for (CartItem item : cartItems) {
            if (item.getBarcodeId().equals(barcodeId)) {
                return item;
            }
        }
        return null;
    }

    private void removeSelectedItem() {
        CartItem selected = cartTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            updateStatus("Select an item to remove.");
            return;
        }

        cartItems.remove(selected);
        updateTotals();
        updateStatus("Removed " + selected.getName() + ".");
    }

    private void checkout() {
        if (cartItems.isEmpty()) {
            updateStatus("Cart is empty.");
            return;
        }

        List<CartItem> receiptItems = List.copyOf(cartItems);
        BigDecimal total = calculateReceiptTotal(receiptItems);
        Optional<BigDecimal> maybeReceivedAmount = requestReceivedAmount(total);
        if (maybeReceivedAmount.isEmpty()) {
            updateStatus("Checkout canceled.");
            return;
        }

        BigDecimal receivedAmount = maybeReceivedAmount.get();
        BigDecimal change = receivedAmount.subtract(total).setScale(2, RoundingMode.HALF_UP);
        BigDecimal vat = calculateVat(total);
        BigDecimal vatableSales = calculateVatableSales(total);

        try {
            long transactionId = databaseHelper.saveTransaction(
                    currentEmployee,
                    receiptItems,
                    vatableSales,
                    vat,
                    total,
                    receivedAmount,
                    change
            );
            String receipt = buildReceipt(transactionId, currentEmployee, receiptItems, total, receivedAmount, change);
            Path receiptFile = saveReceipt(receipt);
            cartItems.clear();
            loadProductCatalog();
            refreshCategoryFilterOptions();
            updateProductFilter();
            updateTotals();
            updateStatus("Checkout complete. Receipt #" + transactionId + ". Change: " + currencyFormat.format(change)
                    + ". Receipt saved to " + receiptFile + ".");
            showReceipt(receipt);
        } catch (SQLException exception) {
            showError("Checkout Failed", exception.getMessage());
        } catch (IOException exception) {
            showError("Receipt Failed", exception.getMessage());
        }
    }

    private void loadProductCatalog() throws SQLException {
        productCatalog.setAll(databaseHelper.listProducts().values());
    }

    private void reloadCatalogAndSelect(TableView<Product> table, String barcodeId) throws SQLException {
        loadProductCatalog();
        refreshCategoryFilterOptions();
        updateProductFilter();

        productCatalog.stream()
                .filter(product -> product.barcodeId().equals(barcodeId))
                .findFirst()
                .ifPresent(product -> {
                    table.getSelectionModel().select(product);
                    productTable.getSelectionModel().select(product);
                    table.scrollTo(product);
                    productTable.scrollTo(product);
                });
    }

    private void refreshCategoryFilterOptions() {
        if (categoryFilter == null) {
            return;
        }

        String selectedCategory = categoryFilter.getValue();
        List<String> categories = new ArrayList<>();
        categories.add(ALL_CATEGORIES);
        categories.addAll(new TreeSet<>(productCatalog.stream().map(Product::category).toList()));

        categoryFilter.setItems(FXCollections.observableArrayList(categories));
        if (selectedCategory != null && categories.contains(selectedCategory)) {
            categoryFilter.setValue(selectedCategory);
        } else {
            categoryFilter.setValue(ALL_CATEGORIES);
        }
    }

    private void updateProductFilter() {
        String category = categoryFilter == null ? ALL_CATEGORIES : categoryFilter.getValue();
        String query = productSearchField == null ? "" : productSearchField.getText().trim().toLowerCase(Locale.ROOT);

        filteredProducts.setPredicate(product -> {
            boolean categoryMatches = category == null
                    || ALL_CATEGORIES.equals(category)
                    || product.category().equals(category);
            boolean searchMatches = query.isBlank()
                    || product.barcodeId().toLowerCase(Locale.ROOT).contains(query)
                    || product.category().toLowerCase(Locale.ROOT).contains(query)
                    || product.name().toLowerCase(Locale.ROOT).contains(query)
                    || product.sizeWeight().toLowerCase(Locale.ROOT).contains(query);
            return categoryMatches && searchMatches;
        });
    }

    private void updateTotals() {
        BigDecimal receiptTotal = calculateReceiptTotal(cartItems);
        BigDecimal vat = calculateVat(receiptTotal);
        BigDecimal vatableSales = calculateVatableSales(receiptTotal);

        if (vatableSalesValue != null) {
            vatableSalesValue.setText(currencyFormat.format(vatableSales));
            vatValue.setText(currencyFormat.format(vat));
            totalValue.setText(currencyFormat.format(receiptTotal));
        }
        if (cartSummaryValue != null) {
            int units = countCartUnits();
            cartSummaryValue.setText(units + (units == 1 ? " item" : " items"));
        }
    }

    private BigDecimal calculateReceiptTotal(List<CartItem> items) {
        return items.stream()
                .map(CartItem::getLineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateVat(BigDecimal total) {
        return total.multiply(VAT_RATE).divide(VAT_DIVISOR, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal calculateVatableSales(BigDecimal total) {
        return total.subtract(calculateVat(total)).setScale(2, RoundingMode.HALF_UP);
    }

    private Optional<BigDecimal> requestReceivedAmount(BigDecimal total) {
        Dialog<BigDecimal> dialog = new Dialog<>();
        dialog.setTitle("Payment");

        ButtonType checkoutButton = new ButtonType("Complete Checkout", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(checkoutButton, ButtonType.CANCEL);

        TextField receivedField = new TextField();
        receivedField.setPromptText("Received amount");
        receivedField.setText(total.setScale(2, RoundingMode.HALF_UP).toPlainString());

        Label totalLabel = new Label("Total: " + currencyFormat.format(total));
        Label messageLabel = new Label();
        messageLabel.getStyleClass().add("status-text");

        VBox content = new VBox(10, totalLabel, receivedField, messageLabel);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);

        Button completeButton = (Button) dialog.getDialogPane().lookupButton(checkoutButton);
        completeButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            try {
                BigDecimal received = parsePrice(receivedField.getText());
                if (received.compareTo(total) < 0) {
                    messageLabel.setText("Received amount is short by "
                            + currencyFormat.format(total.subtract(received)) + ".");
                    event.consume();
                }
            } catch (IllegalArgumentException exception) {
                messageLabel.setText(exception.getMessage());
                event.consume();
            }
        });

        dialog.setResultConverter(button -> {
            if (button == checkoutButton) {
                return parsePrice(receivedField.getText());
            }
            return null;
        });

        return dialog.showAndWait();
    }

    private String buildReceipt(
            long transactionId,
            Employee cashier,
            List<CartItem> items,
            BigDecimal total,
            BigDecimal receivedAmount,
            BigDecimal change
    ) {
        BigDecimal vat = calculateVat(total);
        BigDecimal vatableSales = calculateVatableSales(total);

        StringBuilder receipt = new StringBuilder();
        receipt.append("Delta Super Mart Cashier\n");
        receipt.append("Super POS v1.2\n");
        receipt.append("Receipt #: ").append(transactionId).append("\n");
        receipt.append("Cashier: ").append(cashier.name()).append("\n");
        receipt.append("Receipt Date: ")
                .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .append("\n");
        receipt.append("========================================\n");
        receipt.append(String.format("%-5s %-18s %3s %10s%n", "ID", "Item", "Qty", "Total"));
        receipt.append("----------------------------------------\n");

        for (CartItem item : items) {
            String name = item.getName();
            if (name.length() > 18) {
                name = name.substring(0, 18);
            }
            receipt.append(String.format(
                    "%-5s %-18s %3d %10s%n",
                    item.getBarcodeId(),
                    name,
                    item.getQuantity(),
                    currencyFormat.format(item.getLineTotal())
            ));
        }

        receipt.append("----------------------------------------\n");
        receipt.append(String.format("%-27s %10s%n", "VATable Sales", currencyFormat.format(vatableSales)));
        receipt.append(String.format("%-27s %10s%n", "VAT 12% included", currencyFormat.format(vat)));
        receipt.append(String.format("%-27s %10s%n", "TOTAL", currencyFormat.format(total)));
        receipt.append(String.format("%-27s %10s%n", "Received", currencyFormat.format(receivedAmount)));
        receipt.append(String.format("%-27s %10s%n", "Change", currencyFormat.format(change)));
        receipt.append("========================================\n");
        receipt.append("Thank you for shopping!\n");
        return receipt.toString();
    }

    private Path saveReceipt(String receipt) throws IOException {
        Path receiptsDirectory = Path.of("data", "receipts");
        Files.createDirectories(receiptsDirectory);
        String filename = "receipt-"
                + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
                + ".txt";
        Path receiptFile = receiptsDirectory.resolve(filename);
        Files.writeString(receiptFile, receipt);
        return receiptFile;
    }

    private void showReceipt(String receipt) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("Receipt");
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        TextArea receiptArea = new TextArea(receipt);
        receiptArea.setEditable(false);
        receiptArea.setWrapText(false);
        receiptArea.setFont(Font.font("Menlo", 12));
        receiptArea.setPrefColumnCount(48);
        receiptArea.setPrefRowCount(24);

        ButtonType printButtonType = new ButtonType("Print Receipt", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().add(0, printButtonType);
        dialog.getDialogPane().setContent(receiptArea);

        Button printButton = (Button) dialog.getDialogPane().lookupButton(printButtonType);
        printButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            event.consume();
            printReceipt(receipt, dialog.getDialogPane().getScene().getWindow());
        });

        dialog.showAndWait();
    }

    private void printReceipt(String receipt, javafx.stage.Window owner) {
        PrinterJob job = PrinterJob.createPrinterJob();
        if (job == null) {
            showError("Print Failed", "No printer is available.");
            return;
        }

        Text receiptText = new Text(receipt);
        receiptText.setFont(Font.font("Menlo", 10));

        if (job.showPrintDialog(owner) && job.printPage(receiptText)) {
            job.endJob();
            updateStatus("Receipt sent to printer.");
        } else {
            job.cancelJob();
        }
    }

    private BigDecimal parsePrice(String input) {
        String normalized = input == null ? ""
                : input.trim()
                        .replace("PHP", "")
                        .replace("₱", "")
                        .replace(",", "");
        if (normalized.isBlank()) {
            throw new IllegalArgumentException("Enter a valid price.");
        }

        try {
            BigDecimal price = new BigDecimal(normalized).setScale(2, RoundingMode.HALF_UP);
            if (price.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException("Price cannot be negative.");
            }
            return price;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Enter a valid price.");
        }
    }

    private NumberFormat createCurrencyFormat() {
        NumberFormat format = NumberFormat.getCurrencyInstance(new Locale("en", "PH"));
        format.setCurrency(Currency.getInstance("PHP"));
        return format;
    }

    private void updateStatus(String message) {
        if (statusValue != null) {
            statusValue.setText(message);
        }
    }

    private void showInfo(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void showError(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
