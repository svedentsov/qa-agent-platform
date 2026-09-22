import { describe, expect, it } from 'vitest';
import { pushMessageEvaluatorDatasetSubjectAdapter } from './pushDatasetSubjectAdapterRegistry';

describe('push dataset v1 schema contract', () => {
  it('uses the approved input and oracle schema references without aliases', () => {
    const { inputSchema, oracleSchema } = pushMessageEvaluatorDatasetSubjectAdapter.schema;

    expect(inputSchema).toEqual({
      schemaId: 'push-dataset-input-v1',
      version: 1,
      fingerprint: '6cfa8bf79ada51cd1548924fddc5b695c41271c7b4d333f60ede915037732c40',
    });
    expect(oracleSchema).toEqual({
      schemaId: 'push-dataset-oracle-v1',
      version: 1,
      fingerprint: 'f314743e797763e0888cdde2552f70d4e06379d2563a4fc375a988d0d70e4ecb',
    });
  });
});
