package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;

/**
 * A typed extension point for one dataset subject.  Implementations expose a
 * versioned schema; they never receive an unvalidated free-form payload.
 */
public interface VersionedDatasetSubjectAdapter {

    VersionedSubjectSchema subjectSchema();
}
