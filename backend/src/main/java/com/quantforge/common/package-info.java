/**
 * Shared technical building blocks (rate limiting, clock, generic error handling).
 *
 * <p>An <b>open</b> module: its sub-packages are usable by every other module. In DDD terms
 * a small <i>shared kernel</i>. It must stay small and purely technical, with no business
 * concepts, and it never depends on a feature module. Otherwise "common" becomes the place
 * where everything ends up and everything depends on.
 */
@ApplicationModule(displayName = "Common", type = ApplicationModule.Type.OPEN)
package com.quantforge.common;

import org.springframework.modulith.ApplicationModule;