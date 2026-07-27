import { beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from '../../../api';
import { getTestCasesByProject } from './testCaseCoreApi';

vi.mock('../../../api', () => ({
  api: {
    get: vi.fn(),
  },
}));

describe('testCaseCoreApi.getTestCasesByProject', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    vi.mocked(api.get).mockResolvedValue({ data: [] });
  });

  it('hides archived test cases by default', async () => {
    await getTestCasesByProject('project-1');

    expect(api.get).toHaveBeenCalledWith('/tms/projects/project-1/test-cases', {
      params: { includeArchived: false },
    });
  });

  it('requests archived test cases for the archived-status filter', async () => {
    await getTestCasesByProject('project-1', 0, 20, true);

    expect(api.get).toHaveBeenCalledWith('/tms/projects/project-1/test-cases', {
      params: { includeArchived: true },
    });
  });
});
