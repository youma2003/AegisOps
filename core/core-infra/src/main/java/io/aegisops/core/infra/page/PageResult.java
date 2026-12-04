package io.aegisops.core.infra.page;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * One page of a list, with what a client needs to show "page 2 of 7":
 * <pre>
 * {"items":[...],"page":1,"size":50,"totalItems":312,"totalPages":7}
 * </pre>
 */
public record PageResult<T>(List<T> items, int page, int size, long totalItems) {

    public PageResult {
        items = List.copyOf(Objects.requireNonNull(items, "items"));
        if (page < 0 || size < 1 || totalItems < 0) {
            throw new IllegalArgumentException("invalid page " + page + "/" + size + "/" + totalItems);
        }
    }

    public static <T> PageResult<T> of(List<T> items, PageQuery query, long totalItems) {
        return new PageResult<>(items, query.page(), query.size(), totalItems);
    }

    /** Named as a getter so JSON writers include it as {@code totalPages}. */
    public long getTotalPages() {
        return (totalItems + size - 1) / size;
    }

    public <R> PageResult<R> map(Function<? super T, ? extends R> mapper) {
        return new PageResult<>(items.stream().<R>map(mapper).toList(), page, size, totalItems);
    }
}
