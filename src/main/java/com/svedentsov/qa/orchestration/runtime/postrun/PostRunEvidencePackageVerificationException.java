package com.svedentsov.qa.orchestration.runtime.postrun;

/** A frozen evidence package could not be proved intact and must never reach learning. */
final class PostRunEvidencePackageVerificationException extends RuntimeException {

    private final String reasonCode;

    PostRunEvidencePackageVerificationException(String reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode == null || reasonCode.isBlank()
                ? "evidence_package_invalid"
                : reasonCode;
    }

    PostRunEvidencePackageVerificationException(String reasonCode, String message, Throwable cause) {
        super(message, cause);
        this.reasonCode = reasonCode == null || reasonCode.isBlank()
                ? "evidence_package_invalid"
                : reasonCode;
    }

    String reasonCode() {
        return reasonCode;
    }
}
