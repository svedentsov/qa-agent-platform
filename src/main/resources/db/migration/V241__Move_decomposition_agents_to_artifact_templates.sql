UPDATE agent_templates
SET input_policy_json = COALESCE(input_policy_json, '{}'::jsonb) || '{
  "decompositionProfileId": "8e8c29c2-7c70-4d0e-a06a-b9b30ef5ec4f",
  "decompositionProfileVersionId": "d19b918b-9b8b-4e5b-bb35-f36c658489dd",
  "decompositionConfig": {
    "schema": "knowledge-decomposition-config/v1",
    "granularity": "HYBRID",
    "structure": {
      "preserveHeadingTree": true,
      "preserveTables": true,
      "preserveCodeBlocks": true,
      "maxSectionChars": 9000,
      "chunkOverlapChars": 1000
    },
    "agents": {
      "documentStructureAnalyst": true,
      "tocRecoveryAgent": true,
      "sectionBoundaryDetector": true,
      "requirementExtractionSpecialist": true,
      "workflowExtractionSpecialist": true,
      "integrationFlowSpecialist": true,
      "eventContractSpecialist": true,
      "apiContractSpecialist": true,
      "configurationSpecialist": true,
      "dataContractSpecialist": true,
      "testDataSpecialist": true,
      "businessRuleClassifier": true,
      "domainEntityMapper": true,
      "dependencyMapper": true,
      "sourceCitationVerifier": true,
      "fragmentDeduplicationSpecialist": true,
      "fragmentOverlapResolver": true,
      "consistencyCheckerSpecialist": true,
      "openQuestionDetector": true,
      "testabilityScorer": true,
      "riskPriorityScorer": true,
      "coveragePlanner": true,
      "draftGenerationContextBuilder": true,
      "fragmentTitleNormalizer": true,
      "languageAndDomainNormalizer": true,
      "versionDiffAnalyst": true,
      "regressionImpactAnalyst": true,
      "humanReviewAssistant": true
    },
    "qualityGates": {
      "minCoverageScore": 0.85,
      "minCitationIntegrity": 0.95,
      "maxDuplicateRate": 0.08,
      "minAverageTestability": 0.7,
      "failOnBlockingOpenQuestions": false
    },
    "humanReview": {
      "requiredBeforePersist": true,
      "requiredForLowConfidence": true,
      "lowConfidenceThreshold": 0.65
    }
  }
}'::jsonb,
    updated_at = NOW()
WHERE key = 'table-description-page';

COMMENT ON COLUMN agent_templates.input_policy_json IS 'Template input policy, including source preferences and default decomposition agent configuration.';
