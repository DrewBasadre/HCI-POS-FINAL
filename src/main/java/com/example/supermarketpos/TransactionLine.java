package com.example.supermarketpos;

import java.math.BigDecimal;

public record TransactionLine(
        String barcodeId,
        String productName,
        String category,
        String sizeWeight,
        BigDecimal unitPrice,
        int quantity,
        BigDecimal lineTotal
) {
}

