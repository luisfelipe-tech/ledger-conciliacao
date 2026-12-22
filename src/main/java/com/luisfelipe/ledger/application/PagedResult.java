package com.luisfelipe.ledger.application;

import java.util.List;

public record PagedResult<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

    public static <T> PagedResult<T> of(List<T> items, int page, int size, long totalElements) {
        int totalPages = totalElements == 0 ? 0 : (int) Math.ceil((double) totalElements / size);
        return new PagedResult<>(List.copyOf(items), page, size, totalElements, totalPages);
    }
}
