package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.reference.PushReferenceContractPolicy;
import com.svedentsov.qa.pushquality.domain
        .PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain
        .PushSemanticOutputContracts.ClaimType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.reference.PushReferenceContractPolicy.*;

/**
 * Immutable, bounded source-of-truth contracts for reference-aware evaluation.
 *
 * <p>Snapshots contain project-owned commercial and brand facts only. User,
 * recipient and push content are deliberately absent.</p>
 */
public final class PushReferenceContracts {

    public static final String SCHEMA_VERSION =
            "push-reference-snapshot-v1";
    public static final String EVALUATION_VERSION =
            "push-reference-evaluation-v1";
    public static final int MAX_REFERENCE_EVIDENCE = 32;

    private PushReferenceContracts() {
    }

    public enum TerminologyMode {
        ALLOW,
        DENY
    }

    public enum Availability {
        AVAILABLE,
        UNAVAILABLE,
        UNKNOWN
    }

    public enum ReferenceKind {
        BRAND_GUIDE,
        TERMINOLOGY,
        PROMOTION,
        PRODUCT,
        OFFER,
        ELIGIBILITY,
        CAMPAIGN_OBJECTIVE,
        DELIVERY_SLA
    }

    public record BrandGuide(
            String guideRef,
            String brandName,
            String locale,
            List<String> approvedBrandNames,
            List<String> forbiddenPhrases,
            List<String> voiceCodes
    ) {

        public BrandGuide {
            guideRef = reference(guideRef, "guideRef");
            brandName = text(brandName, "brandName", 160);
            locale = languageTag(locale);
            approvedBrandNames = textList(
                    approvedBrandNames,
                    32,
                    160,
                    "approvedBrandNames"
            );
            if (approvedBrandNames.isEmpty()) {
                throw new IllegalArgumentException(
                        "approvedBrandNames must not be empty"
                );
            }
            forbiddenPhrases = textList(
                    forbiddenPhrases,
                    100,
                    160,
                    "forbiddenPhrases"
            );
            voiceCodes = codeList(voiceCodes, 32, "voiceCodes");
        }
    }

    public record TerminologyRule(
            String ruleRef,
            TerminologyMode mode,
            String phrase,
            String canonicalReplacement,
            Severity severity
    ) {

        public TerminologyRule {
            ruleRef = reference(ruleRef, "ruleRef");
            mode = Objects.requireNonNull(mode, "mode");
            phrase = text(phrase, "phrase", 160);
            canonicalReplacement = nullableText(
                    canonicalReplacement,
                    "canonicalReplacement",
                    160
            );
            severity = Objects.requireNonNull(severity, "severity");
            if (mode == TerminologyMode.ALLOW
                    && canonicalReplacement != null) {
                throw new IllegalArgumentException(
                        "ALLOW terminology cannot prescribe a replacement"
                );
            }
            if (severity == Severity.CRITICAL) {
                throw new IllegalArgumentException(
                        "Reference terminology cannot mint CRITICAL"
                );
            }
        }
    }

    public record PromotionRule(
            String promotionRef,
            List<String> aliases,
            List<String> campaignTypes,
            Instant activeFrom,
            Instant activeTo,
            BigDecimal discountPercent,
            Long minimumOrderMinor,
            String currency,
            List<String> productRefs,
            String eligibilityRef,
            List<String> requiredQualifierPhrases
    ) {

        public PromotionRule {
            promotionRef = reference(promotionRef, "promotionRef");
            aliases = textList(aliases, 32, 160, "promotion aliases");
            campaignTypes = PushReferenceContractPolicy.campaignTypes(
                    campaignTypes
            );
            activeFrom = Objects.requireNonNull(activeFrom, "activeFrom");
            activeTo = Objects.requireNonNull(activeTo, "activeTo");
            if (!activeFrom.isBefore(activeTo)) {
                throw new IllegalArgumentException(
                        "promotion validity window is invalid"
                );
            }
            if (discountPercent != null
                    && (discountPercent.signum() < 0
                    || discountPercent.compareTo(
                    BigDecimal.valueOf(100)
            ) > 0
                    || discountPercent.scale() > 4)) {
                throw new IllegalArgumentException(
                        "discountPercent is invalid"
                );
            }
            minimumOrderMinor = minorAmount(
                    minimumOrderMinor,
                    "minimumOrderMinor"
            );
            currency = moneyCurrency(
                    currency,
                    discountPercent != null || minimumOrderMinor != null
            );
            productRefs = references(
                    productRefs,
                    200,
                    "promotion productRefs"
            );
            eligibilityRef = nullableReference(
                    eligibilityRef,
                    "eligibilityRef"
            );
            requiredQualifierPhrases = textList(
                    requiredQualifierPhrases,
                    20,
                    160,
                    "requiredQualifierPhrases"
            );
        }
    }

    public record ProductCatalogEntry(
            String productRef,
            String canonicalName,
            List<String> aliases,
            boolean active
    ) {

        public ProductCatalogEntry {
            productRef = reference(productRef, "productRef");
            canonicalName = text(
                    canonicalName,
                    "canonicalName",
                    240
            );
            aliases = textList(aliases, 32, 240, "product aliases");
        }
    }

    public record ProductOffer(
            String offerRef,
            String productRef,
            Long priceMinor,
            String currency,
            Availability availability,
            Instant validFrom,
            Instant validTo
    ) {

        public ProductOffer {
            offerRef = reference(offerRef, "offerRef");
            productRef = reference(productRef, "productRef");
            priceMinor = minorAmount(priceMinor, "priceMinor");
            currency = moneyCurrency(currency, priceMinor != null);
            availability = Objects.requireNonNull(
                    availability,
                    "availability"
            );
            validFrom = Objects.requireNonNull(validFrom, "validFrom");
            validTo = Objects.requireNonNull(validTo, "validTo");
            if (!validFrom.isBefore(validTo)) {
                throw new IllegalArgumentException(
                        "offer validity window is invalid"
                );
            }
        }
    }

    public record EligibilityRule(
            String eligibilityRef,
            String audienceCode,
            List<String> campaignTypes,
            List<String> requiredQualifierPhrases,
            boolean restricted
    ) {

        public EligibilityRule {
            eligibilityRef = reference(
                    eligibilityRef,
                    "eligibilityRef"
            );
            audienceCode = code(audienceCode, "audienceCode");
            campaignTypes = PushReferenceContractPolicy.campaignTypes(
                    campaignTypes
            );
            requiredQualifierPhrases = textList(
                    requiredQualifierPhrases,
                    20,
                    160,
                    "eligibility requiredQualifierPhrases"
            );
            if (restricted && requiredQualifierPhrases.isEmpty()) {
                throw new IllegalArgumentException(
                        "Restricted eligibility requires a bounded qualifier"
                );
            }
        }
    }

    public record CampaignObjectiveRule(
            String objectiveRef,
            String campaignType,
            String objectiveCode,
            List<String> allowedClaimTypes,
            List<String> requiredCtaPhrases
    ) {

        public CampaignObjectiveRule {
            objectiveRef = reference(objectiveRef, "objectiveRef");
            campaignType = PushReferenceContractPolicy.campaignType(
                    campaignType
            );
            objectiveCode = code(objectiveCode, "objectiveCode");
            allowedClaimTypes = codeList(
                    allowedClaimTypes,
                    ClaimType.values().length,
                    "allowedClaimTypes"
            );
            allowedClaimTypes.forEach(value -> {
                try {
                    ClaimType.valueOf(value);
                } catch (IllegalArgumentException error) {
                    throw new IllegalArgumentException(
                            "Unknown allowed claim type: " + value
                    );
                }
            });
            requiredCtaPhrases = textList(
                    requiredCtaPhrases,
                    20,
                    160,
                    "requiredCtaPhrases"
            );
        }
    }

    public record DeliverySlaRule(
            String slaRef,
            List<String> campaignTypes,
            int maximumMinutes,
            Long deliveryFeeMinor,
            String currency,
            List<String> serviceAreaCodes,
            List<String> requiredQualifierPhrases,
            Instant validFrom,
            Instant validTo
    ) {

        public DeliverySlaRule {
            slaRef = reference(slaRef, "slaRef");
            campaignTypes = PushReferenceContractPolicy.campaignTypes(
                    campaignTypes
            );
            if (maximumMinutes < 1 || maximumMinutes > 43_200) {
                throw new IllegalArgumentException(
                        "maximumMinutes is invalid"
                );
            }
            deliveryFeeMinor = minorAmount(
                    deliveryFeeMinor,
                    "deliveryFeeMinor"
            );
            currency = moneyCurrency(
                    currency,
                    deliveryFeeMinor != null
            );
            serviceAreaCodes = codeList(
                    serviceAreaCodes,
                    100,
                    "serviceAreaCodes"
            );
            requiredQualifierPhrases = textList(
                    requiredQualifierPhrases,
                    20,
                    160,
                    "delivery requiredQualifierPhrases"
            );
            validFrom = Objects.requireNonNull(validFrom, "validFrom");
            validTo = Objects.requireNonNull(validTo, "validTo");
            if (!validFrom.isBefore(validTo)) {
                throw new IllegalArgumentException(
                        "delivery SLA validity window is invalid"
                );
            }
        }
    }

    public record ReferenceSnapshotPayload(
            String schemaVersion,
            BrandGuide brandGuide,
            List<TerminologyRule> terminology,
            List<PromotionRule> promotions,
            List<ProductCatalogEntry> products,
            List<ProductOffer> offers,
            List<EligibilityRule> eligibility,
            List<CampaignObjectiveRule> campaignObjectives,
            List<DeliverySlaRule> deliverySlas
    ) {

        public ReferenceSnapshotPayload {
            if (!SCHEMA_VERSION.equals(schemaVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported reference schema version"
                );
            }
            terminology = bounded(
                    terminology,
                    500,
                    "terminology"
            );
            promotions = bounded(promotions, 200, "promotions");
            products = bounded(products, 1_000, "products");
            offers = bounded(offers, 1_000, "offers");
            eligibility = bounded(eligibility, 200, "eligibility");
            campaignObjectives = bounded(
                    campaignObjectives,
                    50,
                    "campaignObjectives"
            );
            deliverySlas = bounded(
                    deliverySlas,
                    200,
                    "deliverySlas"
            );
            unique(terminology, TerminologyRule::ruleRef, "terminology");
            unique(promotions, PromotionRule::promotionRef, "promotions");
            unique(products, ProductCatalogEntry::productRef, "products");
            unique(offers, ProductOffer::offerRef, "offers");
            unique(
                    eligibility,
                    EligibilityRule::eligibilityRef,
                    "eligibility"
            );
            unique(
                    campaignObjectives,
                    CampaignObjectiveRule::objectiveRef,
                    "campaignObjectives"
            );
            unique(
                    deliverySlas,
                    DeliverySlaRule::slaRef,
                    "deliverySlas"
            );
            validateReferences(
                    promotions,
                    products,
                    offers,
                    eligibility
            );
            validateUnambiguousOffers(offers);
            validateCampaignObjectives(campaignObjectives);
        }

        @JsonIgnore
        public boolean empty() {
            return brandGuide == null
                    && terminology.isEmpty()
                    && promotions.isEmpty()
                    && products.isEmpty()
                    && offers.isEmpty()
                    && eligibility.isEmpty()
                    && campaignObjectives.isEmpty()
                    && deliverySlas.isEmpty();
        }
    }

    public record PublishReferenceSnapshotCommand(
            UUID snapshotId,
            UUID projectId,
            String name,
            String actorId,
            Instant effectiveFrom,
            Instant effectiveTo,
            ReferenceSnapshotPayload payload,
            String payloadHash,
            Instant createdAt
    ) {

        public PublishReferenceSnapshotCommand {
            Objects.requireNonNull(snapshotId, "snapshotId");
            Objects.requireNonNull(projectId, "projectId");
            name = text(name, "name", 160);
            actorId = text(actorId, "actorId", 160);
            effectiveFrom = Objects.requireNonNull(
                    effectiveFrom,
                    "effectiveFrom"
            );
            effectiveTo = Objects.requireNonNull(
                    effectiveTo,
                    "effectiveTo"
            );
            if (!effectiveFrom.isBefore(effectiveTo)) {
                throw new IllegalArgumentException(
                        "Reference snapshot validity window is invalid"
                );
            }
            payload = Objects.requireNonNull(payload, "payload");
            if (payload.empty()) {
                throw new IllegalArgumentException(
                        "Reference snapshot must contain at least one source"
                );
            }
            payloadHash = hash(payloadHash, "payloadHash");
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record ReferenceSnapshot(
            UUID id,
            UUID projectId,
            int version,
            String name,
            Instant effectiveFrom,
            Instant effectiveTo,
            ReferenceSnapshotPayload payload,
            String payloadHash,
            String createdBy,
            Instant createdAt
    ) {

        public ReferenceSnapshot {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            if (version < 1) {
                throw new IllegalArgumentException(
                        "Reference snapshot version must be positive"
                );
            }
            name = text(name, "name", 160);
            effectiveFrom = Objects.requireNonNull(
                    effectiveFrom,
                    "effectiveFrom"
            );
            effectiveTo = Objects.requireNonNull(
                    effectiveTo,
                    "effectiveTo"
            );
            if (!effectiveFrom.isBefore(effectiveTo)) {
                throw new IllegalArgumentException(
                        "Reference snapshot validity window is invalid"
                );
            }
            payload = Objects.requireNonNull(payload, "payload");
            payloadHash = hash(payloadHash, "payloadHash");
            createdBy = text(createdBy, "createdBy", 160);
            createdAt = Objects.requireNonNull(createdAt, "createdAt");
        }

        public boolean effectiveAt(Instant instant) {
            Instant value = Objects.requireNonNull(instant, "instant");
            return !value.isBefore(effectiveFrom)
                    && value.isBefore(effectiveTo);
        }
    }

    public record ReferenceSnapshotSummary(
            UUID id,
            int version,
            String name,
            Instant effectiveFrom,
            Instant effectiveTo,
            String payloadHash,
            Instant createdAt
    ) {

        public ReferenceSnapshotSummary {
            Objects.requireNonNull(id, "id");
            if (version < 1) {
                throw new IllegalArgumentException(
                        "Reference snapshot version must be positive"
                );
            }
            name = text(name, "name", 160);
            Objects.requireNonNull(effectiveFrom, "effectiveFrom");
            Objects.requireNonNull(effectiveTo, "effectiveTo");
            payloadHash = hash(payloadHash, "payloadHash");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    public record BoundReferenceSnapshot(
            ReferenceSnapshot snapshot,
            String campaignType,
            String campaignContext,
            Instant runStartedAt
    ) {

        public BoundReferenceSnapshot {
            snapshot = Objects.requireNonNull(snapshot, "snapshot");
            campaignType = PushReferenceContractPolicy.campaignType(
                    campaignType
            );
            campaignContext = nullableText(
                    campaignContext,
                    "campaignContext",
                    2_000
            );
            runStartedAt = Objects.requireNonNull(
                    runStartedAt,
                    "runStartedAt"
            );
            if (!snapshot.effectiveAt(runStartedAt)) {
                throw new IllegalArgumentException(
                        "Bound reference snapshot is not effective at run start"
                );
            }
        }
    }

}
