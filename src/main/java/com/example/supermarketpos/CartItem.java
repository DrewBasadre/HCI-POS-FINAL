package com.example.supermarketpos;

import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;

import java.math.BigDecimal;

public final class CartItem {
    private final Product product;
    private final IntegerProperty quantity;

    public CartItem(Product product) {
        this(product, 1);
    }

    public CartItem(Product product, int quantity) {
        this.product = product;
        this.quantity = new SimpleIntegerProperty(quantity);
    }

    public Product getProduct() {
        return product;
    }

    public String getBarcodeId() {
        return product.barcodeId();
    }

    public String getName() {
        return product.name();
    }

    public String getCategory() {
        return product.category();
    }

    public String getSizeWeight() {
        return product.sizeWeight();
    }

    public BigDecimal getUnitPrice() {
        return product.price();
    }

    public int getQuantity() {
        return quantity.get();
    }

    public IntegerProperty quantityProperty() {
        return quantity;
    }

    public void incrementQuantity() {
        addQuantity(1);
    }

    public void addQuantity(int amount) {
        quantity.set(quantity.get() + amount);
    }

    public void setQuantity(int quantity) {
        this.quantity.set(quantity);
    }

    public BigDecimal getLineTotal() {
        return product.price().multiply(BigDecimal.valueOf(getQuantity()));
    }
}
