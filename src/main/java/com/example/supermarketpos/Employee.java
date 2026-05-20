package com.example.supermarketpos;

public record Employee(
        int id,
        String name,
        String createdAt
) {
    @Override
    public String toString() {
        return name;
    }
}

