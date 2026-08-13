package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ConfigurableProfileForm;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.AvailabilityStatus;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.PolicyBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersion;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ProfileVersionDetail;
import com.svedentsov.qa.pushquality.domain.PushProfilePublicationContracts.ScoreBinding;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushProfileVersionDetailSerializationTest {

    private final ObjectMapper mapper = JsonMapper.builder()
        .enable(MapperFeature.ACCEPT_CASE_INSENSITIVE_ENUMS)
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .build()
        .findAndRegisterModules()
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    void serializesHistoricalTwoEvaluatorVersionDetail() throws Exception {
        ConfigurableProfileForm form = mapper.readValue("""
            {
              "schemaVersion":"push-evaluation-profile-v1",
              "name":"Рекомендуемый профиль push-проверки",
              "description":"Общий профиль для последовательного запуска выбранных проверок.",
              "preset":"RECOMMENDED",
              "scope":{
                "campaignTypes":["PROMO","SERVICE","WINBACK"],
                "locales":["ru-RU"],
                "platforms":["ANDROID","IOS","WEB"],
                "providers":["FCM","APNS","HUAWEI"]
              },
              "allowances":{
                "emojiAllowed":true,
                "discountsAllowed":true,
                "freeDeliveryAllowed":true,
                "limitedUrgencyAllowed":false
              },
              "evaluatorBindings":[
                {"evaluatorCode":"TOV_TITLE_LENGTH","evaluatorVersionId":"8637d5fa-6bcd-4be5-9084-1295c515ff84"},
                {"evaluatorCode":"TOV_FRIENDLY_TONE","evaluatorVersionId":"95cbd208-b7f1-453d-b454-c61e8becfbdc"}
              ]
            }
            """, ConfigurableProfileForm.class);
        PolicyBinding policy = mapper.readValue("""
            {
              "policyId":"stored-evaluator-profile",
              "policyVersion":"stored-evaluator-profile-v1",
              "locale":"ru-RU",
              "policyStatus":"PUBLISHED",
              "sourceDigest":"8e68ebf2292b2c1bf6643500195b34a1a28db82095597f1fc9d793d7869174c7",
              "sourceCoverageDigest":"8e68ebf2292b2c1bf6643500195b34a1a28db82095597f1fc9d793d7869174c7",
              "policyDigest":"a57bf3f923dea543bd457903c0b90651bd3f83355a6903faef8804ee9f2ecdf4",
              "ruleCatalogDigest":"8e68ebf2292b2c1bf6643500195b34a1a28db82095597f1fc9d793d7869174c7",
              "referenceVersions":{
                "editorialLexiconVersion":"NOT_APPLICABLE",
                "painWordListVersion":"NOT_APPLICABLE",
                "brandDictionaryVersion":"NOT_APPLICABLE",
                "emojiPolicyVersion":"NOT_APPLICABLE",
                "holidayPolicyVersion":"NOT_APPLICABLE",
                "countryPolicyVersion":"NOT_APPLICABLE",
                "legalReferenceVersion":"NOT_APPLICABLE",
                "productCatalogSnapshotId":"NOT_APPLICABLE"
              }
            }
            """, PolicyBinding.class);
        ScoreBinding score = mapper.readValue("""
            {
              "definitionVersion":"push-evaluator-equal-weight-score-definition-v1",
              "definitionDigest":"21c4c9defa860d21037da3f43bfefa54080bac735251cba8ea5621ac5a007211",
              "reducerVersion":"push-evaluator-average-reducer-v1",
              "formulaCode":"EQUAL_COMPLETED_EVALUATOR_AVERAGE_V1",
              "scorePolicyVersion":"push-evaluator-equal-weight-policy-v1",
              "scorePolicyDigest":"b36a6f1867417a9532578a471ed7344949211cd5a3dacb20e24819b2845489db",
              "weights":{"TOV_TITLE_LENGTH":1,"TOV_FRIENDLY_TONE":1},
              "rowThreshold":0,
              "batchThreshold":0,
              "reaction":"SHOW"
            }
            """, ScoreBinding.class);
        ProfileVersion version = new ProfileVersion(
            UUID.fromString("4034dea9-7a66-4469-b90c-22296b8a0519"),
            UUID.fromString("4036e4f0-4388-47ef-99ac-21210ecd1746"),
            1,
            form.name(),
            form.description(),
            AvailabilityStatus.PUBLISHED,
            false,
            "bda1f583d6a48bcb32714c30ebdfb27d0dfb2344f900ba8cb14ee932710a29af",
            policy,
            score,
            "ca303118-15a4-4fa5-8a3c-b5ef23dbd6f6",
            Instant.parse("2026-08-09T18:01:55.562755Z"),
            null,
            null,
            null
        );

        String json = mapper.writeValueAsString(new ProfileVersionDetail(
            version,
            form,
            "e1526261588ad426b53973cb941cb66424005aa56d3c197de546592ffd8a6734"
        ));

        assertThat(mapper.readTree(json).at("/form/evaluatorBindings"))
            .hasSize(2);
    }

}
