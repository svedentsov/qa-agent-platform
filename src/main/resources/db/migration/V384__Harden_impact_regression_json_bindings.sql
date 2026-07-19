ALTER TABLE agent_workspace_regression_assessments
    DROP CONSTRAINT IF EXISTS chk_workspace_regression_document_binding;

ALTER TABLE agent_workspace_regression_assessments
    ADD CONSTRAINT chk_workspace_regression_document_binding CHECK ((
        jsonb_typeof(assessment_json::JSONB) = 'object'
        AND assessment_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND assessment_json::JSONB ->> 'workspaceId' = workspace_id::TEXT
        AND assessment_json::JSONB ->> 'idempotencyKey' = idempotency_key
        AND assessment_json::JSONB ->> 'assessmentHash' = assessment_hash
        AND CASE jsonb_typeof(assessment_json::JSONB -> 'createdAt')
            WHEN 'number' THEN to_timestamp((assessment_json::JSONB ->> 'createdAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (assessment_json::JSONB ->> 'createdAt')::TIMESTAMPTZ
            ELSE NULL
        END = created_at
        AND assessment_json::JSONB #>> '{diff,repositoryId}' = repository_id
        AND assessment_json::JSONB #>> '{diff,base,ref}' = base_ref
        AND assessment_json::JSONB #>> '{diff,base,commitHash}' = base_commit
        AND assessment_json::JSONB #>> '{diff,head,ref}' = head_ref
        AND assessment_json::JSONB #>> '{diff,head,commitHash}' = head_commit
        AND assessment_json::JSONB #>> '{diff,snapshotHash}' = diff_snapshot_hash
        AND assessment_json::JSONB #>> '{diff,diffHash}' = diff_hash
        AND CASE jsonb_typeof(assessment_json::JSONB #> '{diff,observedAt}')
            WHEN 'number' THEN to_timestamp((assessment_json::JSONB #>> '{diff,observedAt}')::DOUBLE PRECISION)
            WHEN 'string' THEN (assessment_json::JSONB #>> '{diff,observedAt}')::TIMESTAMPTZ
            ELSE NULL
        END = observed_at
        AND assessment_json::JSONB #>> '{impact,diffSnapshotHash}' = diff_snapshot_hash
        AND assessment_json::JSONB #>> '{impact,impactHash}' = impact_hash
        AND assessment_json::JSONB #>> '{affectedTests,diffSnapshotHash}' = diff_snapshot_hash
        AND assessment_json::JSONB #>> '{affectedTests,impactHash}' = impact_hash
        AND assessment_json::JSONB #>> '{affectedTests,testSetHash}' = affected_test_set_hash
        AND assessment_json::JSONB #>> '{plan,diffSnapshotHash}' = diff_snapshot_hash
        AND assessment_json::JSONB #>> '{plan,impactHash}' = impact_hash
        AND assessment_json::JSONB #>> '{plan,affectedTestSetHash}' = affected_test_set_hash
        AND assessment_json::JSONB #>> '{plan,status}' = plan_status
        AND assessment_json::JSONB #>> '{plan,planHash}' = plan_hash
        AND assessment_json::JSONB #>> '{plan,selectedTestSetHash}' = selected_test_set_hash
        AND assessment_json::JSONB #>> '{evaluation,status}' = evaluation_status
        AND (assessment_json::JSONB #>> '{evaluation,targetRecallBasisPoints}')::INTEGER
            = target_recall_basis_points
        AND (assessment_json::JSONB #>> '{evaluation,targetPrecisionBasisPoints}')::INTEGER
            = target_precision_basis_points
        AND CASE
            WHEN recall_basis_points IS NULL THEN
                (assessment_json::JSONB #>> '{evaluation,recall,evaluated}')::BOOLEAN = FALSE
                AND (assessment_json::JSONB #>> '{evaluation,recall,basisPoints}')::INTEGER = 0
            ELSE
                (assessment_json::JSONB #>> '{evaluation,recall,evaluated}')::BOOLEAN = TRUE
                AND (assessment_json::JSONB #>> '{evaluation,recall,basisPoints}')::INTEGER
                    = recall_basis_points
            END
        AND CASE
            WHEN precision_basis_points IS NULL THEN
                (assessment_json::JSONB #>> '{evaluation,precision,evaluated}')::BOOLEAN = FALSE
                AND (assessment_json::JSONB #>> '{evaluation,precision,basisPoints}')::INTEGER = 0
            ELSE
                (assessment_json::JSONB #>> '{evaluation,precision,evaluated}')::BOOLEAN = TRUE
                AND (assessment_json::JSONB #>> '{evaluation,precision,basisPoints}')::INTEGER
                    = precision_basis_points
            END
    ) IS TRUE);

ALTER TABLE agent_workspace_regression_ci_receipts
    DROP CONSTRAINT IF EXISTS chk_workspace_regression_ci_document_binding;

ALTER TABLE agent_workspace_regression_ci_receipts
    ADD CONSTRAINT chk_workspace_regression_ci_document_binding CHECK ((
        jsonb_typeof(receipt_json::JSONB) = 'object'
        AND receipt_json::JSONB ->> 'receiptId' = receipt_id::TEXT
        AND receipt_json::JSONB ->> 'journeyId' = journey_id::TEXT
        AND receipt_json::JSONB ->> 'receiptHash' = receipt_hash
        AND receipt_json::JSONB ->> 'verifierId' = verifier_id
        AND receipt_json::JSONB ->> 'outcome' = outcome
        AND (receipt_json::JSONB ->> 'exitCode')::INTEGER = exit_code
        AND receipt_json::JSONB ->> 'resultDigest' = result_digest
        AND CASE jsonb_typeof(receipt_json::JSONB -> 'startedAt')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB ->> 'startedAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB ->> 'startedAt')::TIMESTAMPTZ
            ELSE NULL
        END = started_at
        AND CASE jsonb_typeof(receipt_json::JSONB -> 'finishedAt')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB ->> 'finishedAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB ->> 'finishedAt')::TIMESTAMPTZ
            ELSE NULL
        END = finished_at
        AND CASE jsonb_typeof(receipt_json::JSONB -> 'verifiedAt')
            WHEN 'number' THEN to_timestamp((receipt_json::JSONB ->> 'verifiedAt')::DOUBLE PRECISION)
            WHEN 'string' THEN (receipt_json::JSONB ->> 'verifiedAt')::TIMESTAMPTZ
            ELSE NULL
        END = verified_at
        AND receipt_json::JSONB #>> '{handle,provider}' = provider
        AND receipt_json::JSONB #>> '{handle,project}' = ci_project
        AND receipt_json::JSONB #>> '{handle,pipeline}' = pipeline
        AND receipt_json::JSONB #>> '{handle,externalRunId}' = external_run_id
        AND (receipt_json::JSONB #>> '{handle,attempt}')::INTEGER = attempt
        AND receipt_json::JSONB #>> '{handle,requestBindingHash}' = request_binding_hash
        AND receipt_json::JSONB #>> '{binding,workspaceId}' = workspace_id::TEXT
        AND receipt_json::JSONB #>> '{binding,bindingHash}' = request_binding_hash
        AND receipt_json::JSONB #>> '{binding,diffSnapshotHash}' = diff_snapshot_hash
        AND receipt_json::JSONB #>> '{binding,baseCommit}' = base_commit
        AND receipt_json::JSONB #>> '{binding,headCommit}' = head_commit
        AND receipt_json::JSONB #>> '{binding,regressionPlanHash}' = plan_hash
        AND receipt_json::JSONB #>> '{binding,selectedTestSetHash}' = selected_test_set_hash
        AND receipt_json::JSONB #>> '{binding,ciConfigurationHash}' = ci_configuration_hash
        AND jsonb_typeof(receipt_json::JSONB -> 'executedTestIds') = 'array'
        AND jsonb_array_length(receipt_json::JSONB -> 'executedTestIds') > 0
        AND jsonb_typeof(receipt_json::JSONB -> 'evidence') = 'array'
        AND jsonb_array_length(receipt_json::JSONB -> 'evidence') > 0
        AND jsonb_path_exists(
            receipt_json::JSONB,
            '$.evidence[*] ? (@.kind == "CI_RUN" && @.integrity == "VERIFIED" && @.contentHash == $digest)',
            jsonb_build_object('digest', result_digest)
        )
    ) IS TRUE);
