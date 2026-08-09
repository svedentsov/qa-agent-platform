package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts
        .NormalizedContent;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .Availability;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .BoundReferenceSnapshot;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .CampaignObjectiveRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .DeliverySlaRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .EligibilityRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ProductCatalogEntry;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ProductOffer;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .PromotionRule;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceKind;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .ReferenceSnapshotPayload;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .TerminologyMode;
import com.svedentsov.qa.pushquality.domain.PushReferenceContracts
        .TerminologyRule;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ReferenceEvidence;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.EVALUATION_VERSION;
import static com.svedentsov.qa.pushquality.domain
        .PushReferenceContracts.MAX_REFERENCE_EVIDENCE;

/**
 * High-precision deterministic validation against one run-pinned reference
 * snapshot. The engine never infers missing facts and never creates CRITICAL
 * findings.
 */
@Component
public final class PushReferenceEvaluationEngine {

    /**
     * Stable inventory of every finding code this engine may emit. The
     * evaluator catalog test keeps this set in bijection with the packaged
     * mandatory definitions, so a new runtime check cannot become invisible.
     */
    public static final Set<String> EVALUATOR_CODES = Set.of(
            "BRAND_GUIDE_FORBIDDEN_PHRASE",
            "TERMINOLOGY_DENYLIST_MATCH",
            "PRODUCT_CATALOG_INACTIVE_REFERENCE",
            "PRODUCT_AVAILABILITY_MISMATCH",
            "PRODUCT_PRICE_MISMATCH",
            "PROMOTION_MINIMUM_ORDER_MISMATCH",
            "PROMOTION_PRODUCT_MISMATCH",
            "PROMOTION_NOT_EFFECTIVE",
            "PROMOTION_DISCOUNT_MISMATCH",
            "PROMOTION_QUALIFIER_MISSING",
            "ELIGIBILITY_QUALIFIER_MISSING",
            "CAMPAIGN_OBJECTIVE_CTA_MISSING",
            "CAMPAIGN_OBJECTIVE_CLAIM_NOT_ALLOWED",
            "DELIVERY_SLA_MISMATCH",
            "DELIVERY_FEE_MISMATCH",
            "DELIVERY_FEE_AMOUNT_MISMATCH",
            "DELIVERY_SLA_QUALIFIER_MISSING"
    );

    private static final Pattern PRICE = Pattern.compile(
            "(?iu)(\\d{1,9}(?:[.,]\\d{1,2})?)\\s*"
                    + "(?:₽|руб(?:\\.|ля|лей)?)"
    );
    private static final Pattern DISCOUNT = Pattern.compile(
            "(?iu)(\\d{1,3}(?:[.,]\\d{1,2})?)\\s*%"
    );
    private static final Pattern MINIMUM_ORDER = Pattern.compile(
            "(?iu)(?:при\\s+заказе|сумм\\p{L}*\\s+заказ\\p{L}*"
                    + "|минимальн\\p{L}*\\s+заказ\\p{L}*)"
                    + "\\s*(?:от|на|—|:)?\\s*"
                    + "(\\d{1,9}(?:[.,]\\d{1,2})?)\\s*"
                    + "(?:₽|руб(?:\\.|ля|лей)?)"
    );
    private static final Pattern DELIVERY_FEE = Pattern.compile(
            "(?iu)(?:стоимост\\p{L}*\\s+доставк\\p{L}*"
                    + "|доставк\\p{L}*\\s+(?:стоит|за))"
                    + "\\s*(\\d{1,9}(?:[.,]\\d{1,2})?)\\s*"
                    + "(?:₽|руб(?:\\.|ля|лей)?)"
    );
    private static final Pattern DELIVERY_SPEED = Pattern.compile(
            "(?iu)(?:за|в\\s+течение)\\s*(\\d{1,4})\\s*"
                    + "(мин(?:ут(?:у|ы)?|\\.)?|час(?:а|ов)?)"
    );
    private static final Pattern FREE_DELIVERY = Pattern.compile(
            "(?iu)(?:бесплатн\\p{L}*\\s+доставк\\p{L}*"
                    + "|доставк\\p{L}*\\s+бесплатн\\p{L}*)"
    );
    private static final Pattern AVAILABILITY_CLAIM = Pattern.compile(
            "(?iu)(?:в\\s+наличии|доступ(?:ен|на|но|ны)"
                    + "|можно\\s+заказать|успейте\\s+заказать)"
    );
    private static final Pattern URGENCY_CLAIM = Pattern.compile(
            "(?iu)(?:только\\s+сегодня|последн\\p{L}*\\s+шанс"
                    + "|прямо\\s+сейчас|срочно)"
    );

    public EvaluationResult evaluate(
            BoundReferenceSnapshot binding,
            NormalizedContent content
    ) {
        EvaluationState state = new EvaluationState(binding, content);
        evaluateBrand(state);
        evaluateTerminology(state);
        evaluateProductsAndOffers(state);
        evaluatePromotionsAndEligibility(state);
        evaluateCampaignObjective(state);
        evaluateDeliverySla(state);
        return state.result();
    }

    private static void evaluateBrand(EvaluationState state) {
        var guide = state.payload().brandGuide();
        if (guide == null) {
            return;
        }
        state.reference(
                ReferenceKind.BRAND_GUIDE,
                guide.guideRef(),
                "BRAND_NAME",
                guide.brandName()
        );
        for (int index = 0;
             index < guide.voiceCodes().size();
             index++) {
            state.reference(
                    ReferenceKind.BRAND_GUIDE,
                    guide.guideRef(),
                    "VOICE_CODE_" + (index + 1),
                    guide.voiceCodes().get(index)
            );
        }
        for (String phrase : guide.forbiddenPhrases()) {
            for (Occurrence occurrence : state.occurrences(phrase)) {
                state.finding(
                        "BRAND_GUIDE_FORBIDDEN_PHRASE",
                        Severity.HIGH,
                        occurrence,
                        "FIX_LANGUAGE_OR_GRAMMAR",
                        ReferenceKind.BRAND_GUIDE,
                        guide.guideRef(),
                        "FORBIDDEN_PHRASE",
                        phrase
                );
            }
        }
    }

    private static void evaluateTerminology(EvaluationState state) {
        Set<String> allowlisted = state.payload().terminology().stream()
                .filter(rule -> rule.mode() == TerminologyMode.ALLOW)
                .map(rule -> fold(rule.phrase()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (TerminologyRule rule : state.payload().terminology()) {
            List<Occurrence> occurrences =
                    state.occurrences(rule.phrase());
            if (occurrences.isEmpty()) {
                continue;
            }
            state.reference(
                    ReferenceKind.TERMINOLOGY,
                    rule.ruleRef(),
                    rule.mode() == TerminologyMode.ALLOW
                            ? "ALLOWED_TERM"
                            : "DENIED_TERM",
                    rule.phrase()
            );
            if (rule.mode() == TerminologyMode.ALLOW
                    || allowlisted.contains(fold(rule.phrase()))) {
                continue;
            }
            for (Occurrence occurrence : occurrences) {
                state.finding(
                        "TERMINOLOGY_DENYLIST_MATCH",
                        rule.severity(),
                        occurrence,
                        "FIX_LANGUAGE_OR_GRAMMAR",
                        ReferenceKind.TERMINOLOGY,
                        rule.ruleRef(),
                        "DENIED_TERM",
                        rule.canonicalReplacement() == null
                                ? rule.phrase()
                                : rule.canonicalReplacement()
                );
            }
        }
    }

    private static void evaluateProductsAndOffers(
            EvaluationState state
    ) {
        List<ProductMatch> matches = new ArrayList<>();
        for (ProductCatalogEntry product : state.payload().products()) {
            Optional<Occurrence> occurrence = names(product).stream()
                    .flatMap(name -> state.occurrences(name).stream())
                    .min(Comparator.comparingInt(
                            Occurrence::startCodePoint
                    ));
            if (occurrence.isEmpty()) {
                continue;
            }
            ProductMatch match = new ProductMatch(
                    product,
                    occurrence.orElseThrow()
            );
            matches.add(match);
            state.reference(
                    ReferenceKind.PRODUCT,
                    product.productRef(),
                    "CANONICAL_NAME",
                    product.canonicalName()
            );
            state.reference(
                    ReferenceKind.PRODUCT,
                    product.productRef(),
                    "ACTIVE",
                    Boolean.toString(product.active())
            );
            if (!product.active()) {
                state.finding(
                        "PRODUCT_CATALOG_INACTIVE_REFERENCE",
                        Severity.HIGH,
                        match.occurrence(),
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.PRODUCT,
                        product.productRef(),
                        "ACTIVE",
                        "false"
                );
            }
        }
        state.productMatches(matches);
        if (matches.size() != 1) {
            return;
        }
        ProductMatch product = matches.getFirst();
        Optional<ProductOffer> offer = state.payload().offers().stream()
                .filter(value -> value.productRef().equals(
                        product.product().productRef()
                ))
                .filter(value -> effective(
                        value.validFrom(),
                        value.validTo(),
                        state.at()
                ))
                .max(Comparator.comparing(ProductOffer::validFrom));
        if (offer.isEmpty()) {
            return;
        }
        ProductOffer selected = offer.orElseThrow();
        state.reference(
                ReferenceKind.OFFER,
                selected.offerRef(),
                "AVAILABILITY",
                selected.availability().name()
        );
        if (selected.priceMinor() != null) {
            state.reference(
                    ReferenceKind.OFFER,
                    selected.offerRef(),
                    "PRICE_MINOR",
                    selected.priceMinor().toString()
            );
            state.reference(
                    ReferenceKind.OFFER,
                    selected.offerRef(),
                    "CURRENCY",
                    selected.currency()
            );
        }
        if (selected.availability() == Availability.UNAVAILABLE) {
            for (Occurrence claim : state.pattern(AVAILABILITY_CLAIM)) {
                state.finding(
                        "PRODUCT_AVAILABILITY_MISMATCH",
                        Severity.HIGH,
                        claim,
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.OFFER,
                        selected.offerRef(),
                        "AVAILABILITY",
                        selected.availability().name()
                );
            }
        }
        if (selected.priceMinor() == null
                || !"RUB".equals(selected.currency())) {
            return;
        }
        List<PatternOccurrence> nonProductAmounts = new ArrayList<>();
        nonProductAmounts.addAll(state.numeric(MINIMUM_ORDER));
        nonProductAmounts.addAll(state.numeric(DELIVERY_FEE));
        for (PatternOccurrence claim : state.numeric(PRICE)) {
            if (nonProductAmounts.stream().anyMatch(value -> overlaps(
                    claim.occurrence(),
                    value.occurrence()
            ))) {
                continue;
            }
            Long claimedMinor = rubleMinor(claim.matcher().group(1));
            if (claimedMinor != null
                    && !claimedMinor.equals(selected.priceMinor())) {
                state.finding(
                        "PRODUCT_PRICE_MISMATCH",
                        Severity.HIGH,
                        claim.occurrence(),
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.OFFER,
                        selected.offerRef(),
                        "PRICE_MINOR",
                        selected.priceMinor().toString()
                );
            }
        }
    }

    private static void evaluatePromotionsAndEligibility(
            EvaluationState state
    ) {
        List<PromotionMatch> mentioned = new ArrayList<>();
        for (PromotionRule promotion : state.payload().promotions()) {
            Optional<Occurrence> occurrence = promotion.aliases().stream()
                    .flatMap(alias -> state.occurrences(alias).stream())
                    .min(Comparator.comparingInt(
                            Occurrence::startCodePoint
                    ));
            occurrence.ifPresent(value -> mentioned.add(
                    new PromotionMatch(promotion, value)
            ));
        }
        List<PatternOccurrence> discountClaims = state.numeric(DISCOUNT);
        PromotionMatch selected = selectPromotion(
                state,
                mentioned,
                discountClaims
        );
        if (selected == null) {
            return;
        }
        PromotionRule promotion = selected.promotion();
        state.reference(
                ReferenceKind.PROMOTION,
                promotion.promotionRef(),
                "ACTIVE_FROM",
                promotion.activeFrom().toString()
        );
        state.reference(
                ReferenceKind.PROMOTION,
                promotion.promotionRef(),
                "ACTIVE_TO",
                promotion.activeTo().toString()
        );
        if (promotion.discountPercent() != null) {
            state.reference(
                    ReferenceKind.PROMOTION,
                    promotion.promotionRef(),
                    "DISCOUNT_PERCENT",
                    promotion.discountPercent()
                            .stripTrailingZeros()
                            .toPlainString()
            );
        }
        if (promotion.minimumOrderMinor() != null) {
            state.reference(
                    ReferenceKind.PROMOTION,
                    promotion.promotionRef(),
                    "MINIMUM_ORDER_MINOR",
                    promotion.minimumOrderMinor().toString()
            );
            state.reference(
                    ReferenceKind.PROMOTION,
                    promotion.promotionRef(),
                    "CURRENCY",
                    promotion.currency()
            );
            if ("RUB".equals(promotion.currency())) {
                for (PatternOccurrence claim :
                        state.numeric(MINIMUM_ORDER)) {
                    Long claimedMinor = rubleMinor(
                            claim.matcher().group(1)
                    );
                    if (claimedMinor != null
                            && !claimedMinor.equals(
                            promotion.minimumOrderMinor()
                    )) {
                        state.finding(
                                "PROMOTION_MINIMUM_ORDER_MISMATCH",
                                Severity.HIGH,
                                claim.occurrence(),
                                "VERIFY_OR_REMOVE_CLAIM",
                                ReferenceKind.PROMOTION,
                                promotion.promotionRef(),
                                "MINIMUM_ORDER_MINOR",
                                promotion.minimumOrderMinor().toString()
                        );
                    }
                }
            }
        }
        for (ProductMatch product : state.productMatches()) {
            if (!promotion.productRefs().isEmpty()
                    && !promotion.productRefs().contains(
                    product.product().productRef()
            )) {
                state.finding(
                        "PROMOTION_PRODUCT_MISMATCH",
                        Severity.HIGH,
                        product.occurrence(),
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.PROMOTION,
                        promotion.promotionRef(),
                        "PRODUCT_SCOPE",
                        "NOT_APPLICABLE_TO:"
                                + product.product().productRef()
                );
            }
        }
        boolean effective = effective(
                promotion.activeFrom(),
                promotion.activeTo(),
                state.at()
        ) && appliesToCampaign(
                promotion.campaignTypes(),
                state.campaignType()
        );
        if (!effective) {
            state.finding(
                    "PROMOTION_NOT_EFFECTIVE",
                    Severity.HIGH,
                    selected.occurrence(),
                    "VERIFY_OR_REMOVE_CLAIM",
                    ReferenceKind.PROMOTION,
                    promotion.promotionRef(),
                    "EFFECTIVE",
                    "false"
            );
        }
        if (promotion.discountPercent() != null) {
            for (PatternOccurrence claim : discountClaims) {
                BigDecimal claimed = decimal(
                        claim.matcher().group(1)
                );
                if (claimed != null
                        && claimed.compareTo(
                        promotion.discountPercent()
                ) != 0) {
                    state.finding(
                            "PROMOTION_DISCOUNT_MISMATCH",
                            Severity.HIGH,
                            claim.occurrence(),
                            "VERIFY_OR_REMOVE_CLAIM",
                            ReferenceKind.PROMOTION,
                            promotion.promotionRef(),
                            "DISCOUNT_PERCENT",
                            promotion.discountPercent()
                                    .stripTrailingZeros()
                                    .toPlainString()
                    );
                }
            }
        }
        if (!promotion.requiredQualifierPhrases().isEmpty()
                && !state.containsAny(
                promotion.requiredQualifierPhrases()
        )) {
            state.finding(
                    "PROMOTION_QUALIFIER_MISSING",
                    Severity.HIGH,
                    selected.occurrence(),
                    "VERIFY_OR_REMOVE_CLAIM",
                    ReferenceKind.PROMOTION,
                    promotion.promotionRef(),
                    "REQUIRED_QUALIFIER",
                    promotion.requiredQualifierPhrases().getFirst()
            );
        }
        if (promotion.eligibilityRef() != null) {
            state.payload().eligibility().stream()
                    .filter(rule -> rule.eligibilityRef().equals(
                            promotion.eligibilityRef()
                    ))
                    .findFirst()
                    .ifPresent(rule -> evaluateEligibility(
                            state,
                            rule,
                            selected.occurrence()
                    ));
        }
    }

    private static PromotionMatch selectPromotion(
            EvaluationState state,
            List<PromotionMatch> mentioned,
            List<PatternOccurrence> discountClaims
    ) {
        if (mentioned.size() == 1) {
            return mentioned.getFirst();
        }
        if (mentioned.size() > 1 || discountClaims.isEmpty()) {
            return null;
        }
        List<PromotionRule> applicable = state.payload().promotions()
                .stream()
                .filter(rule -> effective(
                        rule.activeFrom(),
                        rule.activeTo(),
                        state.at()
                ))
                .filter(rule -> appliesToCampaign(
                        rule.campaignTypes(),
                        state.campaignType()
                ))
                .toList();
        return applicable.size() == 1
                ? new PromotionMatch(
                applicable.getFirst(),
                discountClaims.getFirst().occurrence()
        )
                : null;
    }

    private static void evaluateEligibility(
            EvaluationState state,
            EligibilityRule rule,
            Occurrence occurrence
    ) {
        state.reference(
                ReferenceKind.ELIGIBILITY,
                rule.eligibilityRef(),
                "AUDIENCE_CODE",
                rule.audienceCode()
        );
        if (rule.restricted()
                && appliesToCampaign(
                rule.campaignTypes(),
                state.campaignType()
        )
                && !state.containsAny(
                rule.requiredQualifierPhrases()
        )) {
            state.finding(
                    "ELIGIBILITY_QUALIFIER_MISSING",
                    Severity.HIGH,
                    occurrence,
                    "VERIFY_OR_REMOVE_CLAIM",
                    ReferenceKind.ELIGIBILITY,
                    rule.eligibilityRef(),
                    "REQUIRED_QUALIFIER",
                    rule.requiredQualifierPhrases().getFirst()
            );
        }
    }

    private static void evaluateCampaignObjective(
            EvaluationState state
    ) {
        List<CampaignObjectiveRule> applicable =
                state.payload().campaignObjectives().stream()
                        .filter(rule -> rule.campaignType().equals(
                                state.campaignType()
                        ))
                        .toList();
        CampaignObjectiveRule selected = selectByContext(
                applicable,
                state.campaignContext(),
                CampaignObjectiveRule::objectiveCode
        );
        if (selected == null) {
            return;
        }
        state.reference(
                ReferenceKind.CAMPAIGN_OBJECTIVE,
                selected.objectiveRef(),
                "OBJECTIVE_CODE",
                selected.objectiveCode()
        );
        if (!selected.requiredCtaPhrases().isEmpty()
                && !state.containsAny(selected.requiredCtaPhrases())) {
            state.finding(
                    "CAMPAIGN_OBJECTIVE_CTA_MISSING",
                    Severity.MEDIUM,
                    state.anchor(),
                    "VERIFY_OR_REMOVE_CLAIM",
                    ReferenceKind.CAMPAIGN_OBJECTIVE,
                    selected.objectiveRef(),
                    "REQUIRED_CTA",
                    selected.requiredCtaPhrases().getFirst()
            );
        }
        Set<ClaimType> allowed = selected.allowedClaimTypes().stream()
                .map(ClaimType::valueOf)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (allowed.isEmpty()) {
            return;
        }
        for (ClaimOccurrence claim : state.claims()) {
            if (!allowed.contains(claim.type())) {
                state.finding(
                        "CAMPAIGN_OBJECTIVE_CLAIM_NOT_ALLOWED",
                        Severity.MEDIUM,
                        claim.occurrence(),
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.CAMPAIGN_OBJECTIVE,
                        selected.objectiveRef(),
                        "ALLOWED_CLAIM_TYPES",
                        String.join(",", selected.allowedClaimTypes())
                );
            }
        }
    }

    private static void evaluateDeliverySla(EvaluationState state) {
        List<PatternOccurrence> speedClaims =
                state.numeric(DELIVERY_SPEED);
        List<PatternOccurrence> feeClaims =
                state.numeric(DELIVERY_FEE);
        List<Occurrence> freeClaims = state.pattern(FREE_DELIVERY);
        if (speedClaims.isEmpty()
                && feeClaims.isEmpty()
                && freeClaims.isEmpty()) {
            return;
        }
        List<DeliverySlaRule> applicable =
                state.payload().deliverySlas().stream()
                        .filter(rule -> appliesToCampaign(
                                rule.campaignTypes(),
                                state.campaignType()
                        ))
                        .filter(rule -> effective(
                                rule.validFrom(),
                                rule.validTo(),
                                state.at()
                        ))
                        .toList();
        DeliverySlaRule selected = selectByContext(
                applicable,
                state.campaignContext(),
                rule -> String.join(",", rule.serviceAreaCodes())
        );
        if (selected == null) {
            return;
        }
        state.reference(
                ReferenceKind.DELIVERY_SLA,
                selected.slaRef(),
                "MAXIMUM_MINUTES",
                Integer.toString(selected.maximumMinutes())
        );
        if (selected.deliveryFeeMinor() != null) {
            state.reference(
                    ReferenceKind.DELIVERY_SLA,
                    selected.slaRef(),
                    "DELIVERY_FEE_MINOR",
                    selected.deliveryFeeMinor().toString()
            );
            state.reference(
                    ReferenceKind.DELIVERY_SLA,
                    selected.slaRef(),
                    "CURRENCY",
                    selected.currency()
            );
        }
        for (PatternOccurrence claim : speedClaims) {
            int amount = Integer.parseInt(claim.matcher().group(1));
            String unit = fold(claim.matcher().group(2));
            int minutes = unit.startsWith("час")
                    ? Math.multiplyExact(amount, 60)
                    : amount;
            if (minutes != selected.maximumMinutes()) {
                state.finding(
                        "DELIVERY_SLA_MISMATCH",
                        Severity.HIGH,
                        claim.occurrence(),
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.DELIVERY_SLA,
                        selected.slaRef(),
                        "MAXIMUM_MINUTES",
                        Integer.toString(selected.maximumMinutes())
                );
            }
        }
        if (selected.deliveryFeeMinor() != null
                && selected.deliveryFeeMinor() != 0) {
            for (Occurrence occurrence : freeClaims) {
                state.finding(
                        "DELIVERY_FEE_MISMATCH",
                        Severity.HIGH,
                        occurrence,
                        "VERIFY_OR_REMOVE_CLAIM",
                        ReferenceKind.DELIVERY_SLA,
                        selected.slaRef(),
                        "DELIVERY_FEE_MINOR",
                        selected.deliveryFeeMinor().toString()
                );
            }
        }
        if (selected.deliveryFeeMinor() != null
                && "RUB".equals(selected.currency())) {
            for (PatternOccurrence claim : feeClaims) {
                Long claimedMinor = rubleMinor(
                        claim.matcher().group(1)
                );
                if (claimedMinor != null
                        && !claimedMinor.equals(
                        selected.deliveryFeeMinor()
                )) {
                    state.finding(
                            "DELIVERY_FEE_AMOUNT_MISMATCH",
                            Severity.HIGH,
                            claim.occurrence(),
                            "VERIFY_OR_REMOVE_CLAIM",
                            ReferenceKind.DELIVERY_SLA,
                            selected.slaRef(),
                            "DELIVERY_FEE_MINOR",
                            selected.deliveryFeeMinor().toString()
                    );
                }
            }
        }
        if (!selected.requiredQualifierPhrases().isEmpty()
                && !state.containsAny(
                selected.requiredQualifierPhrases()
        )) {
            Occurrence evidence = !speedClaims.isEmpty()
                    ? speedClaims.getFirst().occurrence()
                    : !feeClaims.isEmpty()
                            ? feeClaims.getFirst().occurrence()
                            : freeClaims.getFirst();
            state.finding(
                    "DELIVERY_SLA_QUALIFIER_MISSING",
                    Severity.HIGH,
                    evidence,
                    "VERIFY_OR_REMOVE_CLAIM",
                    ReferenceKind.DELIVERY_SLA,
                    selected.slaRef(),
                    "REQUIRED_QUALIFIER",
                    selected.requiredQualifierPhrases().getFirst()
            );
        }
    }

    private static List<String> names(ProductCatalogEntry product) {
        List<String> result = new ArrayList<>();
        result.add(product.canonicalName());
        result.addAll(product.aliases());
        return List.copyOf(result);
    }

    private static boolean appliesToCampaign(
            List<String> campaignTypes,
            String campaignType
    ) {
        return campaignTypes.isEmpty()
                || campaignTypes.contains(campaignType);
    }

    private static boolean effective(
            Instant from,
            Instant to,
            Instant at
    ) {
        return !at.isBefore(from) && at.isBefore(to);
    }

    private static <T> T selectByContext(
            List<T> values,
            String context,
            java.util.function.Function<T, String> discriminator
    ) {
        if (values.size() == 1) {
            return values.getFirst();
        }
        if (context == null) {
            return null;
        }
        List<T> matching = values.stream()
                .filter(value -> containsIgnoreCase(
                        context,
                        discriminator.apply(value)
                ))
                .toList();
        return matching.size() == 1 ? matching.getFirst() : null;
    }

    private static Long rubleMinor(String literal) {
        BigDecimal value = decimal(literal);
        if (value == null || value.signum() < 0) {
            return null;
        }
        try {
            return value.movePointRight(2).longValueExact();
        } catch (ArithmeticException error) {
            return null;
        }
    }

    private static BigDecimal decimal(String literal) {
        try {
            return new BigDecimal(literal.replace(',', '.'));
        } catch (RuntimeException error) {
            return null;
        }
    }

    private static boolean containsIgnoreCase(
            String value,
            String candidate
    ) {
        return fold(value).contains(fold(candidate));
    }

    private static boolean overlaps(
            Occurrence first,
            Occurrence second
    ) {
        return first.field() == second.field()
                && first.startCodePoint() < second.endCodePoint()
                && second.startCodePoint() < first.endCodePoint();
    }

    private static String fold(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT);
    }

    private static String digest(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array());
                digest.update(bytes);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (Exception error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    public record EvaluationResult(
            List<RuleFinding> findings,
            List<ReferenceEvidence> referenceEvidence
    ) {

        public EvaluationResult {
            findings = List.copyOf(findings);
            referenceEvidence = List.copyOf(referenceEvidence);
        }

        public static EvaluationResult empty() {
            return new EvaluationResult(List.of(), List.of());
        }
    }

    private static final class EvaluationState {

        private final BoundReferenceSnapshot binding;
        private final NormalizedContent content;
        private final List<RuleFinding> findings = new ArrayList<>();
        private final List<ReferenceEvidence> references = new ArrayList<>();
        private final Set<String> findingKeys = new LinkedHashSet<>();
        private final Set<String> referenceKeys = new LinkedHashSet<>();
        private List<ProductMatch> productMatches = List.of();

        private EvaluationState(
                BoundReferenceSnapshot binding,
                NormalizedContent content
        ) {
            this.binding = java.util.Objects.requireNonNull(
                    binding,
                    "binding"
            );
            this.content = java.util.Objects.requireNonNull(
                    content,
                    "content"
            );
        }

        private ReferenceSnapshotPayload payload() {
            return binding.snapshot().payload();
        }

        private Instant at() {
            return binding.runStartedAt();
        }

        private String campaignType() {
            return binding.campaignType();
        }

        private String campaignContext() {
            return binding.campaignContext();
        }

        private void productMatches(List<ProductMatch> matches) {
            productMatches = List.copyOf(matches);
        }

        private List<ProductMatch> productMatches() {
            return productMatches;
        }

        private Occurrence anchor() {
            if (!content.title().isEmpty()) {
                return new Occurrence(
                        ContentField.TITLE,
                        0,
                        content.title().codePointCount(
                                0,
                                content.title().length()
                        ),
                        content.title()
                );
            }
            return new Occurrence(
                    ContentField.DESCRIPTION,
                    0,
                    content.description().codePointCount(
                            0,
                            content.description().length()
                    ),
                    content.description()
            );
        }

        private List<Occurrence> occurrences(String phrase) {
            List<Occurrence> result = new ArrayList<>();
            result.addAll(PushReferenceEvaluationEngine.occurrences(
                    ContentField.TITLE,
                    content.title(),
                    phrase
            ));
            result.addAll(PushReferenceEvaluationEngine.occurrences(
                    ContentField.DESCRIPTION,
                    content.description(),
                    phrase
            ));
            return List.copyOf(result);
        }

        private List<Occurrence> pattern(Pattern pattern) {
            return numeric(pattern).stream()
                    .map(PatternOccurrence::occurrence)
                    .toList();
        }

        private List<PatternOccurrence> numeric(Pattern pattern) {
            List<PatternOccurrence> result = new ArrayList<>();
            matches(ContentField.TITLE, content.title(), pattern, result);
            matches(
                    ContentField.DESCRIPTION,
                    content.description(),
                    pattern,
                    result
            );
            return List.copyOf(result);
        }

        private boolean containsAny(List<String> phrases) {
            return phrases.stream().anyMatch(
                    phrase -> !occurrences(phrase).isEmpty()
            );
        }

        private List<ClaimOccurrence> claims() {
            List<ClaimOccurrence> result = new ArrayList<>();
            numeric(PRICE).forEach(value -> result.add(
                    new ClaimOccurrence(
                            ClaimType.PRICE,
                            value.occurrence()
                    )
            ));
            numeric(DISCOUNT).forEach(value -> result.add(
                    new ClaimOccurrence(
                            ClaimType.DISCOUNT,
                            value.occurrence()
                    )
            ));
            numeric(DELIVERY_SPEED).forEach(value -> result.add(
                    new ClaimOccurrence(
                            ClaimType.DELIVERY_SPEED,
                            value.occurrence()
                    )
            ));
            pattern(FREE_DELIVERY).forEach(value -> result.add(
                    new ClaimOccurrence(ClaimType.FREE_DELIVERY, value)
            ));
            pattern(AVAILABILITY_CLAIM).forEach(value -> result.add(
                    new ClaimOccurrence(ClaimType.AVAILABILITY, value)
            ));
            pattern(URGENCY_CLAIM).forEach(value -> result.add(
                    new ClaimOccurrence(ClaimType.URGENCY, value)
            ));
            return List.copyOf(result);
        }

        private void reference(
                ReferenceKind kind,
                String subjectRef,
                String factCode,
                String factValue
        ) {
            String key = kind.name() + "|" + subjectRef + "|"
                    + factCode + "|" + factValue;
            if (!referenceKeys.add(key)) {
                return;
            }
            String ref = "ref." + digest(
                    binding.snapshot().payloadHash(),
                    key
            ).substring(0, 32);
            references.add(new ReferenceEvidence(
                    ref,
                    binding.snapshot().payloadHash(),
                    kind,
                    subjectRef,
                    factCode,
                    factValue
            ));
        }

        private void finding(
                String ruleCode,
                Severity severity,
                Occurrence occurrence,
                String actionCode,
                ReferenceKind kind,
                String subjectRef,
                String factCode,
                String expectedValue
        ) {
            String key = ruleCode + "|" + occurrence.field() + "|"
                    + occurrence.startCodePoint() + "|"
                    + occurrence.endCodePoint() + "|" + subjectRef;
            if (!findingKeys.add(key)) {
                return;
            }
            reference(
                    kind,
                    subjectRef,
                    factCode,
                    expectedValue
            );
            Map<String, Object> details = new LinkedHashMap<>();
            details.put(
                    "referenceSnapshotHash",
                    binding.snapshot().payloadHash()
            );
            details.put("referenceKind", kind.name());
            details.put("referenceSubject", subjectRef);
            details.put("referenceFactCode", factCode);
            details.put(
                    "referenceExpectedValue",
                    expectedValue
            );
            findings.add(new RuleFinding(
                    ruleCode,
                    EVALUATION_VERSION,
                    severity,
                    false,
                    severity != Severity.INFO
                            && severity != Severity.LOW,
                    List.of(new RuleEvidence(
                            occurrence.field(),
                            occurrence.startCodePoint(),
                            occurrence.endCodePoint(),
                            digest(occurrence.excerpt())
                    )),
                    actionCode,
                    Map.copyOf(details)
            ));
        }

        private EvaluationResult result() {
            List<ReferenceEvidence> bounded = references.stream()
                    .sorted(Comparator.comparing(
                            ReferenceEvidence::evidenceRef
                    ))
                    .limit(MAX_REFERENCE_EVIDENCE)
                    .toList();
            return new EvaluationResult(
                    List.copyOf(findings),
                    bounded
            );
        }
    }

    private static List<Occurrence> occurrences(
            ContentField field,
            String source,
            String phrase
    ) {
        List<Occurrence> result = new ArrayList<>();
        int length = phrase.length();
        if (length == 0 || source.length() < length) {
            return List.of();
        }
        for (int index = 0; index <= source.length() - length; index++) {
            if (!source.regionMatches(
                    true,
                    index,
                    phrase,
                    0,
                    length
            )) {
                continue;
            }
            int end = index + length;
            result.add(new Occurrence(
                    field,
                    source.codePointCount(0, index),
                    source.codePointCount(0, end),
                    source.substring(index, end)
            ));
            index = end - 1;
        }
        return List.copyOf(result);
    }

    private static void matches(
            ContentField field,
            String source,
            Pattern pattern,
            List<PatternOccurrence> target
    ) {
        Matcher matcher = pattern.matcher(source);
        while (matcher.find()) {
            target.add(new PatternOccurrence(
                    new Occurrence(
                            field,
                            source.codePointCount(0, matcher.start()),
                            source.codePointCount(0, matcher.end()),
                            matcher.group()
                    ),
                    matcher.toMatchResult()
            ));
        }
    }

    private record Occurrence(
            ContentField field,
            int startCodePoint,
            int endCodePoint,
            String excerpt
    ) {
    }

    private record PatternOccurrence(
            Occurrence occurrence,
            java.util.regex.MatchResult matcher
    ) {
    }

    private record ProductMatch(
            ProductCatalogEntry product,
            Occurrence occurrence
    ) {
    }

    private record PromotionMatch(
            PromotionRule promotion,
            Occurrence occurrence
    ) {
    }

    private record ClaimOccurrence(
            ClaimType type,
            Occurrence occurrence
    ) {
    }
}
