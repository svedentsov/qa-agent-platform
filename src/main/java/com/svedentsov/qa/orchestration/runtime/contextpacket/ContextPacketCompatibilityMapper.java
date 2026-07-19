package com.svedentsov.qa.orchestration.runtime.contextpacket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;

/**
 * Applies the only compatibility defaults that were part of the signed v1/v2 wire format.
 * New schemas never receive implicit fields: incomplete authority must fail closed.
 */
final class ContextPacketCompatibilityMapper {

    private static final Set<String> TOP_LEVEL_FIELDS = Set.of(
            "schemaVersion", "packetId", "purpose", "keyId", "issuedAt", "expiresAt",
            "sessionId", "branchId", "turnId", "taskId", "parentRunId", "parentExecutionId",
            "delegationParentId", "parentToolCallId", "childExecutionId", "workspaceId",
            "delegatedTarget", "requestedDeliverable", "requestModelName", "decisionDigest",
            "approvalCheckpointDigest", "allowedSources", "evidence", "aclScope",
            "capabilityScope", "toolsetScope", "remainingBudget", "allowScopeExpansion",
            "integritySignature"
    );

    private static final Set<String> ACL_FIELDS = Set.of(
            "username", "userId", "trustLevel", "roles", "permissions", "basePermissions",
            "workflowGrantPermissions", "workflowGrantProvenance", "readScopes", "writeScopes",
            "projectIds", "tenantIds"
    );

    ObjectNode normalize(ObjectNode source) {
        ObjectNode packet = source.deepCopy();
        rejectUnknown(packet, TOP_LEVEL_FIELDS, "ContextPacket");
        String version = text(packet, "schemaVersion");
        boolean legacyV1 = AgentContextPacket.CURRENT_SCHEMA_VERSION.equals(version);
        boolean legacyV2 = AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION.equals(version);
        if (legacyV1) {
            putMissingText(packet, "requestModelName");
        }
        if (legacyV1 || legacyV2) {
            putMissingText(packet, "approvalCheckpointDigest");
            JsonNode rawAcl = packet.get("aclScope");
            if (rawAcl instanceof ObjectNode acl) {
                rejectUnknown(acl, ACL_FIELDS, "ContextPacket.aclScope");
                putMissingText(acl, "username");
                putMissingText(acl, "userId");
                putMissingText(acl, "trustLevel");
                putMissingArray(acl, "basePermissions");
                putMissingArray(acl, "workflowGrantPermissions");
                putMissingArray(acl, "workflowGrantProvenance");
            }
        }
        JsonNode budget = packet.get("remainingBudget");
        if ((legacyV1 || legacyV2
                || AgentContextPacket.AUTHORITY_BOUND_SCHEMA_VERSION.equals(version))
                && budget instanceof ObjectNode objectBudget
                && !objectBudget.has("tokenLimitEnforced")) {
            objectBudget.put("tokenLimitEnforced", false);
        }
        return packet;
    }

    void prepareUnsignedCanonicalView(AgentContextPacket packet, ObjectNode values) {
        values.remove("integritySignature");
        boolean legacyAuthorityEnvelope = AgentContextPacket.CURRENT_SCHEMA_VERSION.equals(packet.schemaVersion())
                || AgentContextPacket.MODEL_BOUND_APPROVAL_SCHEMA_VERSION.equals(packet.schemaVersion());
        if (AgentContextPacket.CURRENT_SCHEMA_VERSION.equals(packet.schemaVersion())) {
            values.remove("requestModelName");
        }
        if (legacyAuthorityEnvelope) {
            values.remove("approvalCheckpointDigest");
            JsonNode rawAcl = values.get("aclScope");
            if (rawAcl instanceof ObjectNode acl) {
                acl.remove("username");
                acl.remove("userId");
                acl.remove("trustLevel");
                acl.remove("basePermissions");
                acl.remove("workflowGrantPermissions");
                acl.remove("workflowGrantProvenance");
            }
        }
        if (!AgentContextPacket.HARDENED_SCHEMA_VERSION.equals(packet.schemaVersion())) {
            JsonNode rawBudget = values.get("remainingBudget");
            if (rawBudget instanceof ObjectNode budget) {
                budget.remove("tokenLimitEnforced");
            }
        }
    }

    private void rejectUnknown(ObjectNode node, Set<String> allowed, String path) {
        node.fieldNames().forEachRemaining(field -> {
            if (!allowed.contains(field)) {
                throw new IllegalArgumentException(path + " contains unknown field " + field);
            }
        });
    }

    private String text(ObjectNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.isTextual() ? "" : value.textValue();
    }

    private void putMissingText(ObjectNode node, String field) {
        if (!node.has(field)) {
            node.put(field, "");
        }
    }

    private void putMissingArray(ObjectNode node, String field) {
        if (!node.has(field)) {
            ArrayNode values = node.arrayNode();
            node.set(field, values);
        }
    }
}
