package com.svedentsov.qa.pushquality.integration.platform;

import com.svedentsov.qa.pushquality.integration.platform.audit.PlatformPushAuditReceiptAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushActorAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushExecutionIdentityAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushPermissionAdapter;
import com.svedentsov.qa.pushquality.integration.platform.identity.PlatformPushProjectAccessAdapter;
import com.svedentsov.qa.pushquality.integration.platform.scoring.PushSoftScoringAdapter;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** Explicit host-side adapter set for the Push Quality module. */
@Configuration(proxyBeanMethods = false)
@Import({
    PlatformPushActorAdapter.class,
    PlatformPushProjectAccessAdapter.class,
    PlatformPushPermissionAdapter.class,
    PlatformPushExecutionIdentityAdapter.class,
    PlatformPushAuditReceiptAdapter.class,
    PushSoftScoringAdapter.class
})
public class PushQualityPlatformAdaptersConfiguration {
}
