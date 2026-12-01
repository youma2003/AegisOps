package io.aegisops.commander.dal.jpa;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Test-only boot class. commander-dal-jpa is a library (no main app), but @DataJpaTest needs a
 * @SpringBootConfiguration to start from; it finds this one by searching up the package tree.
 */
@SpringBootApplication
class TestJpaApplication {
}
