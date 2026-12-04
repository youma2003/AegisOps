package io.aegisops.core.infra.page;

import io.aegisops.core.infra.error.ValidationException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PagingTest {

    @Test
    void queryChecksItsBounds() {
        assertEquals(100, new PageQuery(2, 50).offset());
        assertThrows(ValidationException.class, () -> new PageQuery(-1, 10));
        assertThrows(ValidationException.class, () -> new PageQuery(0, 0));
        assertThrows(ValidationException.class, () -> new PageQuery(0, PageQuery.MAX_SIZE + 1));
    }

    @Test
    void resultCountsPagesAndMaps() {
        PageResult<Integer> page = PageResult.of(List.of(1, 2), new PageQuery(0, 2), 5);
        assertEquals(3, page.getTotalPages());
        assertEquals(List.of("1", "2"), page.map(String::valueOf).items());
        assertEquals(0, PageResult.of(List.of(), PageQuery.first(10), 0).getTotalPages());
    }
}
