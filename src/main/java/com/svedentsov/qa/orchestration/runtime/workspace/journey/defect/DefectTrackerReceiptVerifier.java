package com.svedentsov.qa.orchestration.runtime.workspace.journey.defect;

import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;

/**
 * Проверяет, что дефект действительно создан в трекере из одобренного черновика.
 */
@Component
public final class DefectTrackerReceiptVerifier {

    public DefectCreateRequest request(
        UUID requestId,
        String idempotencyKey,
        DataScope scope,
        DefectDraft draft,
        DefectApproval approval,
        java.time.Instant requestedAt
    ) {
        if (approval.decision() != ApprovalDecision.APPROVED
            || !approval.scopeHash().equals(scope.scopeHash())
            || !approval.defectDraftHash().equals(draft.draftHash())
            || !DefectJourneyHashing.defectDraftHash(draft).equals(draft.draftHash())
            || !DefectJourneyHashing.approvalHash(approval).equals(approval.approvalHash())) {
            throw mismatch("DEFECT_APPROVAL_BINDING_INVALID");
        }
        DefectCreateRequest unhashed = new DefectCreateRequest(
            requestId, idempotencyKey, scope, draft, approval.approvalHash(), requestedAt, NO_HASH
        );
        return new DefectCreateRequest(
            unhashed.requestId(), unhashed.idempotencyKey(), unhashed.scope(), unhashed.draft(),
            unhashed.approvalHash(), unhashed.requestedAt(),
            DefectJourneyHashing.defectCreateRequestHash(unhashed)
        );
    }

    public VerifiedDefectReceipt verify(
        UUID receiptId,
        DefectCreateRequest request,
        DefectHandle handle,
        AuthoritativeDefect authoritative
    ) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(authoritative, "authoritative");
        if (!DefectJourneyHashing.defectCreateRequestHash(request).equals(request.requestHash())
            || !handle.requestHash().equals(request.requestHash())
            || handle.createdAt().isBefore(request.requestedAt())) {
            throw mismatch("DEFECT_CREATE_HANDLE_INVALID");
        }
        if (!handle.equals(authoritative.handle())
            || !authoritative.scopeHash().equals(request.scope().scopeHash())
            || !authoritative.defectDraftHash().equals(request.draft().draftHash())
            || !authoritative.approvalHash().equals(request.approvalHash())) {
            throw mismatch("DEFECT_OFFICIAL_BINDING_MISMATCH");
        }
        boolean verifiedEvidence = authoritative.evidence().stream().anyMatch(item -> item.verified()
            && item.scopeHash().equals(request.scope().scopeHash())
            && item.kind() == EvidenceKind.DEFECT_TRACKER
            && item.contentHash().equals(authoritative.recordDigest())
            && !item.observedAt().isBefore(handle.createdAt()));
        if (!verifiedEvidence || authoritative.evidence().stream()
            .anyMatch(item -> !item.scopeHash().equals(request.scope().scopeHash()))) {
            throw mismatch("DEFECT_OFFICIAL_EVIDENCE_INVALID");
        }
        VerifiedDefectReceipt unhashed = new VerifiedDefectReceipt(
            receiptId, handle, authoritative.scopeHash(), authoritative.defectDraftHash(),
            authoritative.approvalHash(), authoritative.status(), authoritative.recordDigest(),
            authoritative.evidence(), authoritative.fetchedAt(), NO_HASH
        );
        return new VerifiedDefectReceipt(
            unhashed.receiptId(), unhashed.handle(), unhashed.scopeHash(), unhashed.defectDraftHash(),
            unhashed.approvalHash(), unhashed.status(), unhashed.recordDigest(), unhashed.evidence(),
            unhashed.verifiedAt(), DefectJourneyHashing.defectReceiptHash(unhashed)
        );
    }

    private IllegalStateException mismatch(String code) {
        return new IllegalStateException(code);
    }
}
