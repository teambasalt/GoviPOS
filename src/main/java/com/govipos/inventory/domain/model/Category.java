package com.govipos.inventory.domain.model;

import java.util.Objects;

/**
 * Domain model representing a product category in GoviPOS.
 */
public record Category(int id, String name) {

    public Category {
        Objects.requireNonNull(name, "Category name is required");
    }

    @Override
    public String toString() {
        return name;
    }
}
