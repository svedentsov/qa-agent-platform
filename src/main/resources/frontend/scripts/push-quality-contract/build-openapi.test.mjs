import assert from 'node:assert/strict';
import test from 'node:test';
import {
    buildPushQualityAuditOpenApi,
    buildPushQualityOpenApi,
    validateOpenApi,
} from './build-openapi.mjs';

test('Push Quality contracts build deterministically from owned definitions', () => {
    const base = buildPushQualityOpenApi();
    const baseRepeat = buildPushQualityOpenApi();
    const audit = buildPushQualityAuditOpenApi();
    const auditRepeat = buildPushQualityAuditOpenApi();

    assert.deepEqual(baseRepeat, base);
    assert.deepEqual(auditRepeat, audit);
    assert.equal(validateOpenApi(base).operationCount, 94);
    assert.equal(validateOpenApi(audit).operationCount, 88);

    const rerunAuditTarget = {
        $ref: '#/components/schemas/PushEvaluatorRerunAuditTargetV1',
    };
    assert.equal(audit.components.schemas.PushEvaluatorRerunRowTargetV1, undefined);
    assert.equal(audit.components.schemas.PushEvaluatorRerunTargetV1, undefined);
    assert.deepEqual(
        audit.components.schemas.PushEvaluatorRerunRequestV1.properties.target,
        rerunAuditTarget,
    );
    assert.deepEqual(
        audit.components.schemas.PushEvaluatorRerunOperationV1.properties.target,
        rerunAuditTarget,
    );
});

test('audit draft edits require its revision and return the existing run', () => {
    const contract = buildPushQualityAuditOpenApi();
    const source = contract.paths['/api/v1/push-evaluations/{runId}/source'].put;
    const metadata = contract.paths['/api/v1/push-evaluations/{runId}/metadata'].patch;

    assert.equal(source.operationId, 'replacePushEvaluationSourceV1');
    assert.equal(metadata.operationId, 'updatePushEvaluationMetadataV1');
    assert.equal(source.parameters.find(parameter => parameter.name === 'If-Match')?.required, true);
    assert.equal(metadata.parameters.find(parameter => parameter.name === 'If-Match')?.required, true);
    assert.equal(source.requestBody.content['application/octet-stream'].schema.format, 'binary');
    assert.equal(source.responses['200'].content['application/json'].schema.$ref,
        '#/components/schemas/PushEvaluationResponseV1');
    assert.equal(metadata.requestBody.content['application/json'].schema.$ref,
        '#/components/schemas/UpdatePushEvaluationMetadataRequestV1');
    assert.equal(contract.components.schemas.PushEvaluationResponseV1.properties.auditName.maxLength, 160);
    assert.equal(contract.components.schemas.PushEvaluationHistoryItemV1.properties.auditDescription.maxLength, 1000);
});

test('audit contract includes the existing global evaluator archive operation', () => {
    const operation = buildPushQualityAuditOpenApi()
        .paths['/api/v1/push-evaluators/{evaluatorCode}/archive']?.post;

    assert.equal(operation?.operationId, 'archiveGlobalPushEvaluator');
    assert.deepEqual(operation?.tags, ['Push Evaluator Global Catalog']);
    assert.equal(operation?.responses?.['200']?.content?.['application/json']?.schema?.$ref,
        '#/components/schemas/PushGlobalEvaluatorDetailV1');
});
