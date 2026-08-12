/**
 * Durable background evaluation execution and checkpoint coordination.
 *
 * <p>The worker starts only after the explicit application start command and
 * delegates all state-transition validation to the domain/application
 * boundary.</p>
 */
package com.svedentsov.qa.pushquality.worker;
