package com.quantforge;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;

/**
 * Architecture as an executable test.
 *
 * <p>Spring Modulith treats each direct sub-package of {@code com.quantforge} as a module and
 * checks, from the compiled classes:
 * <ul>
 *   <li>no cycles between modules;</li>
 *   <li>modules only use other modules' public API (their top-level package), never
 *       {@code internal}/{@code web} sub-packages;</li>
 *   <li>each module only depends on what its {@code allowedDependencies} declares.</li>
 * </ul>
 *
 * <p>Architecture documented only in a diagram decays silently, one "quick" import at a time.
 * As a test, a violation fails the build on the pull request that introduces it.
 *
 * <p>A plain unit test: it analyses bytecode and starts no Spring context, so it runs fast.
 */
class ModularityTest {

    private final ApplicationModules modules = ApplicationModules.of(QuantforgeApplication.class);

    @Test
    void moduleBoundariesAreRespected() {
        modules.verify();
    }

    /**
     * Writes PlantUML component diagrams and module descriptions to
     * {@code target/spring-modulith-docs}: documentation generated from the code, so it can't
     * drift from it. Handy for the README.
     */
    @Test
    void writeModuleDocumentation() {
        new Documenter(modules).writeDocumentation();
    }
}