package com.example.supermarketpos;

import java.math.BigDecimal;

public record TransactionSummary(
        long id,
        int employeeId,
        String cashierName,
        String transactionTime,
        BigDecimal vatableSales,
        BigDecimal vat,
        BigDecimal total,
        BigDecimal receivedAmount,
        BigDecimal changeAmount
) {
}

