package io.aegisops.core.infra.page;

import io.aegisops.core.infra.error.ValidationException;

/**
 * Which page of a list to read, as in the REST convention {@code ?page=&size=} (docs/conventions.md).
 *
 * @param page 0-based page number
 * @param size items per page, 1 to {@link #MAX_SIZE}
 */
public record PageQuery(int page, int size) {

    public static final int DEFAULT_SIZE = 50;
    public static final int MAX_SIZE = 200;

    public PageQuery {
        if (page < 0) {
            throw new ValidationException("page must be 0 or more, was " + page);
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new ValidationException("size must be between 1 and " + MAX_SIZE + ", was " + size);
        }
    }

    public static PageQuery first(int size) {
        return new PageQuery(0, size);
    }

    /** Index of the first item of this page. */
    public long offset() {
        return (long) page * size;
    }
}
