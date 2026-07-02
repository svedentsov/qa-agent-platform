import { api } from '../../../api';

const BASE_URL = '/tms';

export interface TokenCosts {
  inputCostPer1k: number;
  outputCostPer1k: number;
}

export const getTokenCosts = async (): Promise<TokenCosts> => {
  const response = await api.get<TokenCosts>(`${BASE_URL}/token-costs`);
  return response.data;
};

export interface QuickEditRequest {
  testCaseId: string;
  field: 'type' | 'priority' | 'status';
  value: string;
}

export interface QuickEditResponse {
  testCaseId: string;
  field: string;
  oldValue: unknown;
  newValue: unknown;
  updatedAt: string;
}

export const quickUpdateTestCase = async (
  testCaseId: string,
  request: Omit<QuickEditRequest, 'testCaseId'>
): Promise<QuickEditResponse> => {
  const response = await api.patch<QuickEditResponse>(`${BASE_URL}/quick-edit`, {
    testCaseId,
    field: request.field,
    newValue: request.value,
  });
  return response.data;
};
