package com.example.supermarketpos;

import java.math.BigDecimal;

public record EmployeeSalesSummary(
        Employee employee,
        int transactionCount,
        BigDecimal totalSales
) {
}

