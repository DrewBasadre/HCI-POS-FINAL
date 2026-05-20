package com.example.supermarketpos;

import java.math.BigDecimal;

public record Product(
        String barcodeId,
        String category,
        String name,
        String sizeWeight,
        BigDecimal price,
        int stockQuantity
) {
}
