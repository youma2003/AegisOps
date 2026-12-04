package io.aegisops.shield.dal.jpa;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Test-only boot class. shield-dal-jpa is a library (no main app), but @DataJpaTest needs a
 * @SpringBootConfiguration to start from; it finds this one by searching up the package tree.
 */
@SpringBootApplication
class TestJpaApplication {
}
