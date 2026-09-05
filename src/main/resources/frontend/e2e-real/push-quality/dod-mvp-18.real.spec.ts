import { expect, test } from '@playwright/test';
import type {
  Page,
  Response,
  TestInfo,
} from '@playwright/test';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { createInMemoryCsvFileFromBase64 } from './support/apiCsv';
import {
  loadPushQualityRuntime,
  requirePushQualityProfile,
  requirePushQualityProject,
  type PushQualityRuntimeProfile,
} from './support/runtime';

type RunStatus = {
  runId: string;
  projectId: string;
  status: string;
  sourceSha256: string;
  processedRows: number;
  totalRows: number;
  progress: number;
  verdict: string | null;
  failureCode: string | null;
  partialFailure: boolean;
};

type MetricResult = {
  metricKey: string;
  valueType: string;
  status: 'AVAILABLE' | 'PARTIAL' | 'N/A' | 'EMPTY';
  totalPopulation: number;
  eligiblePopulation: number;
  evaluatedPopulation: number;
  denominatorCode: string | null;
  reasonCounts: Record<string, number>;
  reasonCode: string | null;
  configFingerprint: string;
  populationFingerprint: string;
  [key: string]: unknown;
};

type DashboardResponse = {
  snapshotToken: string;
  runId: string;
  runDecisionVersion: number;
  reviewCutoff: string;
  dataWatermark: string;
  configFingerprint: string;
  filterSchemaVersion: string;
  filtersFingerprint: string;
  appliedFilters: Record<string, unknown>;
  metricCatalogVersion: string;
  registeredMetricCount: number;
  systemBatchVerdict: string | null;
  effectiveBatchVerdict: string | null;
  totalPopulation: number;
  filteredPopulation: number;
  generatedAt: string;
  expiresAt: string;
  isCurrent: boolean;
  metrics: MetricResult[];
};

type RowsResponse = {
  runId: string;
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  runDecisionVersion: number;
  filtersFingerprint: string;
  snapshotTokenHashReference: string;
  isCurrent: boolean;
  items: Array<{
    rowId: string;
    rowNumber: number;
    systemVerdict: string;
    effectiveVerdict: string;
  }>;
};

type TrendResponse = {
  projectId: string;
  metricKey: string;
  points: Array<{
    runId: string;
    configFingerprint: string;
    populationFingerprint: string;
    comparabilityKey: string;
    segment: string;
    metric: MetricResult;
  }>;
};

type OperationalDashboardResponse = {
  projectId: string;
  registeredGroupCount: number;
  presentedGroupCount: number;
  groups: Array<{
    groupKey: string;
    status: string;
    observations: Array<Record<string, unknown>>;
  }>;
};

type MetricExpectation = {
  metricKey: string;
  presentation: 'KPI' | 'CHART' | 'TABLE';
  valueType: string;
  denominatorCode: string | null;
  expectedStatus: MetricResult['status'];
  expectedReasonCode: string | null;
  payloadFields: string[];
};

type ExactState = {
  captureState: 'PENDING_LIVE_CAPTURE' | 'VERIFIED';
  stableMetricsCanonicalSha256: string | null;
  expectedChangedMetricKeys?: string[];
  expectedInvariantMetricKeys?: string[];
};

type ExpectedManifest = {
  schemaVersion: string;
  fixtureId: string;
  fixtureVersion: string;
  fixtureSha256: string;
  profileContract: {
    compatibleProfileName: string;
    compatibleProfileVersion: number;
    compatibleProfileConfigFingerprint: string;
    incompatibleProfileName: string;
    incompatibleProfileVersion: number;
    incompatibleProfileConfigFingerprint: string;
  };
  snapshotContract: {
    totalPopulation: number;
    pageSize: number;
    minimumUiPages: number;
    registeredMetricCount: number;
    presentationCounts: Record<'KPI' | 'CHART' | 'TABLE', number>;
    reviewRowNumber: number;
    reviewAction: 'BLOCK_ROW';
  };
  metricCatalog: MetricExpectation[];
  knownExactInitialValues: Record<string, Record<string, unknown>>;
  stateHashContract: {
    schemaVersion: 'push-quality-dashboard-stable-state-hash-v1';
    liveSemanticVariantMetricKeys: string[];
  };
  states: {
    initial: ExactState;
    postReview: ExactState & { decisionVersionDelta: number };
  };
  uiContract: {
    requiredOperationalGroups: string[];
    forbiddenVisualizationKinds: string[];
  };
  privacyContract: {
    forbiddenRawValues: string[];
  };
};

type DashboardEvidence = {
  etag: string;
  dashboard: DashboardResponse;
};

const enabled = process.env.PUSH_QUALITY_E2E_ENABLED === 'true';
const expectedBaseUrl = 'http://127.0.0.1:8080';
const repositoryRoot = resolve(process.cwd(), '..', '..', '..', '..');
const fixtureName = 'UI-E2E-DASHBOARD.csv';
const fixture = createInMemoryCsvFileFromBase64(fixtureName, 'dXNlcl9pZCx0aXRsZSxkZXNjcmlwdGlvbgpkYXNoYm9hcmQtMDAxLNCX0LDQutCw0Lcg0LPQvtGC0L7QsizQl9Cw0LHQtdGA0LjRgtC1INC30LDQutCw0Lcg0LIg0L/Rg9C90LrRgtC1INCy0YvQtNCw0YfQuApkYXNoYm9hcmQtMDAyLNCU0L7RgdGC0LDQstC60LAg0YHQtdCz0L7QtNC90Y8s0JrRg9GA0YzQtdGAINC/0L7Qt9Cy0L7QvdC40YIg0L/QtdGA0LXQtCDQv9GA0LjQtdC30LTQvtC8CmRhc2hib2FyZC0wMDMs0J7Qv9C70LDRgtCwINC/0L7Qu9GD0YfQtdC90LAs0KfQtdC6INC00L7RgdGC0YPQv9C10L0g0LIg0L/RgNC40LvQvtC20LXQvdC40LgKZGFzaGJvYXJkLTAwNCzQktC+0LfQstGA0LDRgiDQvtGE0L7RgNC80LvQtdC9LNCU0LXQvdGM0LPQuCDQv9C+0YHRgtGD0L/Rj9GCINC/0L4g0L/RgNCw0LLQuNC70LDQvCDQsdCw0L3QutCwCmRhc2hib2FyZC0wMDUs0J/RgNC+0YTQuNC70Ywg0L7QsdC90L7QstC70ZHQvSzQndC+0LLRi9C1INC90LDRgdGC0YDQvtC50LrQuCDRg9C20LUg0L/RgNC40LzQtdC90LXQvdGLCmRhc2hib2FyZC0wMDYs0KHQutC40LTQutCwINC00L3RjyzQntGC0LrRgNC+0LnRgtC1INC/0L7QtNCx0L7RgNC60YMg0YLQvtCy0LDRgNC+0LIKZGFzaGJvYXJkLTAwNyzQodC60LjQtNC60LAg0LTQvdGPLNCe0YLQutGA0L7QudGC0LUg0L/QvtC00LHQvtGA0LrRgyDRgtC+0LLQsNGA0L7QsgpkYXNoYm9hcmQtMDA4LNCS0LDRiCDQt9Cw0LrQsNC3INCz0L7RgtC+0LIs0JXQs9C+INC80L7QttC90L4g0LfQsNCx0YDQsNGC0Ywg0LIg0L/Rg9C90LrRgtC1INCy0YvQtNCw0YfQuApkYXNoYm9hcmQtMDA5LNCU0L7RgdGC0LDQstC60LAg0L/QtdGA0LXQvdC10YHQtdC90LAs0J3QvtCy0LDRjyDQtNCw0YLQsCDQtNC+0YHRgtCw0LLQutC4IOKAlCDQt9Cw0LLRgtGA0LAKZGFzaGJvYXJkLTAxMCzQndC+0LLQsNGPINC00LDRgtCwINC00L7RgdGC0LDQstC60Lgs0JrRg9GA0YzQtdGAINC/0YDQuNC10LTQtdGCINC30LDQstGC0YDQsApkYXNoYm9hcmQtMDExLNCf0YDQuNCy0LXRgiB7e2ZpcnN0X25hbWV9fSzQlNC70Y8g0LLQsNGBINC10YHRgtGMINC90L7QstC+0LUg0L/RgNC10LTQu9C+0LbQtdC90LjQtQpkYXNoYm9hcmQtMDEyLNCh0L7QvtCx0YnQtdC90LjQtSDQtNC70Y8gZGFzaGJvYXJkLTAxMizQktC90YPRgtGA0LXQvdC90LjQuSDQuNC00LXQvdGC0LjRhNC40LrQsNGC0L7RgCDQvdC1INC00L7Qu9C20LXQvSDQvtGC0L7QsdGA0LDQttCw0YLRjNGB0Y8KZGFzaGJvYXJkLTAxMyzQmtC+0L3RgtCw0LrRgiDQtNC70Y8g0LTQvtGB0YLQsNCy0LrQuCzQn9C+0LfQstC+0L3QuNGC0LUg0L/QviDQvdC+0LzQtdGA0YMgKzcgOTk5IDAwMC0wMC0xMwpkYXNoYm9hcmQtMDE0LNCf0L7QtNGC0LLQtdGA0LbQtNC10L3QuNC1INCw0LTRgNC10YHQsCzQn9C40YHRjNC80L4g0L7RgtC/0YDQsNCy0LvQtdC90L4g0L3QsCBkYXNoYm9hcmQtMDE0QGV4YW1wbGUuaW52YWxpZApkYXNoYm9hcmQtMDE1LNCb0YPRh9GI0LDRjyDRhtC10L3QsCDQs9C+0LTQsCzQodC60LjQtNC60LAgNzAlINC00LXQudGB0YLQstGD0LXRgiDRgtC+0LvRjNC60L4g0YHQtdCz0L7QtNC90Y8KZGFzaGJvYXJkLTAxNixPcmRlciByZWFkeSzQl9Cw0LHQtdGA0LjRgtC1INC30LDQutCw0Lcg0LIg0LzQsNCz0LDQt9C40L3QtQpkYXNoYm9hcmQtMDE3LNCaINC+0L/Qu9Cw0YLQtSzQodGD0LzQvNCwINC40LfQvNC10L3QuNC70LDRgdGMCmRhc2hib2FyZC0wMTgs0KHQtdGA0LLQuNGB0L3QvtC1INGD0LLQtdC00L7QvNC70LXQvdC40LUs0J/Qu9Cw0L3QvtCy0YvQtSDRgNCw0LHQvtGC0Ysg0LfQsNCy0LXRgNGI0LXQvdGLCmRhc2hib2FyZC0wMTks0J3QvtCy0LDRjyDRhNGD0L3QutGG0LjRjyzQntCx0L3QvtCy0LjRgtC1INC/0YDQuNC70L7QttC10L3QuNC1INC00LvRjyDQtNC+0YHRgtGD0L/QsApkYXNoYm9hcmQtMDIwLNCR0L7QvdGD0YHRiyDQvdCw0YfQuNGB0LvQtdC90Yss0JHQsNC70LDQvdGBINC+0LHQvdC+0LLQu9GR0L0g0LIg0L/RgNC+0YTQuNC70LUKZGFzaGJvYXJkLTAyMSzQl9Cw0LrQsNC3INC+0YLQvNC10L3RkdC9LNCf0L7QtNGA0L7QsdC90L7RgdGC0Lgg0LTQvtGB0YLRg9C/0L3RiyDQsiDQuNGB0YLQvtGA0LjQuCDQt9Cw0LrQsNC30L7QsgpkYXNoYm9hcmQtMDIyLNCf0LvQsNGC0ZHQtiDQvtGC0LrQu9C+0L3RkdC9LNCf0YDQvtCy0LXRgNGM0YLQtSDRgdC/0L7RgdC+0LEg0L7Qv9C70LDRgtGLCmRhc2hib2FyZC0wMjMs0KLQvtCy0LDRgCDRgdC90L7QstCwINCyINC90LDQu9C40YfQuNC4LNCe0YLQutGA0L7QudGC0LUg0LrQsNGA0YLQvtGH0LrRgyDRgtC+0LLQsNGA0LAKZGFzaGJvYXJkLTAyNCzQndCw0L/QvtC80LjQvdCw0L3QuNC1LNCX0LDQstC10YDRiNC40YLQtSDQvtGE0L7RgNC80LvQtdC90LjQtSDQt9Cw0LrQsNC30LAKZGFzaGJvYXJkLTAyNSzQlNC+0LrRg9C80LXQvdGC0Ysg0LPQvtGC0L7QstGLLNCh0LrQsNGH0LDQudGC0LUg0LjRhSDQsiDQu9C40YfQvdC+0Lwg0LrQsNCx0LjQvdC10YLQtQpkYXNoYm9hcmQtMDI2LNCS0YHRgtGA0LXRh9CwINC/0L7QtNGC0LLQtdGA0LbQtNC10L3QsCzQndCw0YfQsNC70L4g0LfQsNCy0YLRgNCwINCyIDEwOjAwCmRhc2hib2FyZC0wMjcs0J/QvtC00L/QuNGB0LrQsCDQv9GA0L7QtNC70LXQvdCwLNCh0LvQtdC00YPRjtGJ0LXQtSDRgdC/0LjRgdCw0L3QuNC1INGH0LXRgNC10Lcg0LzQtdGB0Y/RhgpkYXNoYm9hcmQtMDI4LNCQ0LTRgNC10YEg0LjQt9C80LXQvdGR0L0s0J3QvtCy0YvQuSDQsNC00YDQtdGBINC/0YDQuNC80LXQvdGR0L0g0Log0LTQvtGB0YLQsNCy0LrQtQpkYXNoYm9hcmQtMDI5LNCa0L7QtCDQv9C+0LTRgtCy0LXRgNC20LTQtdC90LjRjyzQndC40LrQvtC80YMg0L3QtSDRgdC+0L7QsdGJ0LDQudGC0LUg0L7QtNC90L7RgNCw0LfQvtCy0YvQuSDQutC+0LQKZGFzaGJvYXJkLTAzMCzQktGF0L7QtCDQstGL0L/QvtC70L3QtdC9LNCV0YHQu9C4INGN0YLQviDQsdGL0LvQuCDQvdC1INCy0Ysg4oCUINGB0LzQtdC90LjRgtC1INC/0LDRgNC+0LvRjAo=');
// Контракт dashboard живёт в памяти теста; файлового oracle/fallback больше нет.
const expectedManifest = JSON.parse(
  Buffer.from('ewogICJzY2hlbWFWZXJzaW9uIjogInB1c2gtcXVhbGl0eS1kYXNoYm9hcmQtZXhwZWN0ZWQtbWV0cmljcy12MiIsCiAgImZpeHR1cmVJZCI6ICJVSS1FMkUtREFTSEJPQVJEIiwKICAiZml4dHVyZVZlcnNpb24iOiAiMS4wLjAiLAogICJmaXh0dXJlU2hhMjU2IjogImFjZjhjMWVlMmI3ZDJmZTBjZjU2MmZjOGE4YzM5N2Y1YmRjODQ0OTE4MDE1MWE4ZTE4ODVlNDA2ZDA0ZDA0N2QiLAogICJwcm9maWxlQ29udHJhY3QiOiB7CiAgICAiY29tcGF0aWJsZVByb2ZpbGVOYW1lIjogIlBDUUcgRTJFIENvbnRlbnQtb25seSB2MSIsCiAgICAiY29tcGF0aWJsZVByb2ZpbGVWZXJzaW9uIjogMiwKICAgICJjb21wYXRpYmxlUHJvZmlsZUNvbmZpZ0ZpbmdlcnByaW50IjogIjI5OGFiMTM5MTU1MzBkMjhhYmQ0NWUyMTQ2MjMzYjVjN2I2Y2ExMTNiMjNlZTJjZWE1ZmU5YzlmODUyNDI3MGQiLAogICAgImluY29tcGF0aWJsZVByb2ZpbGVOYW1lIjogIlpaIFBDUUcgRTJFIEluY29tcGF0aWJsZSBtZXRyaWNzIHYxIiwKICAgICJpbmNvbXBhdGlibGVQcm9maWxlVmVyc2lvbiI6IDEsCiAgICAiaW5jb21wYXRpYmxlUHJvZmlsZUNvbmZpZ0ZpbmdlcnByaW50IjogImZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmZmYiCiAgfSwKICAic25hcHNob3RDb250cmFjdCI6IHsKICAgICJ0b3RhbFBvcHVsYXRpb24iOiAzMCwKICAgICJwYWdlU2l6ZSI6IDI1LAogICAgIm1pbmltdW1VaVBhZ2VzIjogMiwKICAgICJyZWdpc3RlcmVkTWV0cmljQ291bnQiOiAzMCwKICAgICJwcmVzZW50YXRpb25Db3VudHMiOiB7CiAgICAgICJLUEkiOiAxMiwKICAgICAgIkNIQVJUIjogMTcsCiAgICAgICJUQUJMRSI6IDEKICAgIH0sCiAgICAic25hcHNob3RUb2tlbk11c3ROb3RBcHBlYXJJblVybCI6IHRydWUsCiAgICAiZmlsdGVyRHJpbGxkb3duTXVzdFVzZUFuY2hvclRva2VuIjogdHJ1ZSwKICAgICJleHBsaWNpdFJlZnJlc2hNdXN0RHJvcEFuY2hvclRva2VuIjogdHJ1ZSwKICAgICJyZXZpZXdSb3dOdW1iZXIiOiAxNSwKICAgICJyZXZpZXdBY3Rpb24iOiAiQkxPQ0tfUk9XIgogIH0sCiAgIm1ldHJpY0NhdGFsb2ciOiBbCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAiYmF0Y2hfc3lzdGVtX3ZlcmRpY3QiLAogICAgICAicHJlc2VudGF0aW9uIjogIktQSSIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiU0NBTEFSIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6IG51bGwsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAiYmF0Y2hfZWZmZWN0aXZlX3ZlcmRpY3QiLAogICAgICAicHJlc2VudGF0aW9uIjogIktQSSIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiU0NBTEFSIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6IG51bGwsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAiYmF0Y2hfcXVhbGl0eV9zY29yZSIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiS1BJIiwKICAgICAgInZhbHVlVHlwZSI6ICJTQ0FMQVIiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogbnVsbCwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidmFsdWUiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJ0b3RhbF9yb3dzIiwKICAgICAgInByZXNlbnRhdGlvbiI6ICJLUEkiLAogICAgICAidmFsdWVUeXBlIjogIlNDQUxBUiIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiBudWxsLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiQVZBSUxBQkxFIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6IG51bGwsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJ2YWx1ZSJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogInJlYWR5X3Jvd3MiLAogICAgICAicHJlc2VudGF0aW9uIjogIktQSSIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiU0NBTEFSIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6IG51bGwsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAicmV2aWV3X3Jvd3MiLAogICAgICAicHJlc2VudGF0aW9uIjogIktQSSIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiU0NBTEFSIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6IG51bGwsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAiYmxvY2tlZF9yb3dzIiwKICAgICAgInByZXNlbnRhdGlvbiI6ICJLUEkiLAogICAgICAidmFsdWVUeXBlIjogIlNDQUxBUiIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiBudWxsLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiQVZBSUxBQkxFIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6IG51bGwsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJ2YWx1ZSJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogInJvd192ZXJkaWN0X2Rpc3RyaWJ1dGlvbiIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkNBVEVHT1JZX1NFUklFUyIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInRheG9ub215VmVyc2lvbiIsICJkZW5vbWluYXRvciIsICJidWNrZXRzIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAiZmluZGluZ19zZXZlcml0eV9kaXN0cmlidXRpb24iLAogICAgICAicHJlc2VudGF0aW9uIjogIkNIQVJUIiwKICAgICAgInZhbHVlVHlwZSI6ICJDQVRFR09SWV9TRVJJRVMiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX0ZJTkRJTkdTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidGF4b25vbXlWZXJzaW9uIiwgImRlbm9taW5hdG9yIiwgImJ1Y2tldHMiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJzb2Z0X3Njb3JlX3F1YW50aWxlcyIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiS1BJIiwKICAgICAgInZhbHVlVHlwZSI6ICJRVUFOVElMRVMiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX1JPV1MiLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiQVZBSUxBQkxFIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6IG51bGwsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJxdWFudGlsZU1ldGhvZFZlcnNpb24iLCAicDEwIiwgInA1MCIsICJwOTAiLCAic2FtcGxlQ291bnQiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJzb2Z0X3Njb3JlX2hpc3RvZ3JhbSIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkhJU1RPR1JBTSIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbImJ1Y2tldFNldFZlcnNpb24iLCAiYnVja2V0cyIsICJ1bmRlcmZsb3ciLCAib3ZlcmZsb3ciXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJxdWFsaXR5X2RpbWVuc2lvbl9zdW1tYXJ5IiwKICAgICAgInByZXNlbnRhdGlvbiI6ICJDSEFSVCIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiQ0FURUdPUllfU0VSSUVTIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6ICJGSUxURVJFRF9ST1dTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidGF4b25vbXlWZXJzaW9uIiwgImJ1Y2tldHMiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJpc3N1ZV9jb2RlX2Rpc3RyaWJ1dGlvbiIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkNBVEVHT1JZX1NFUklFUyIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfRklORElOR1MiLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiQVZBSUxBQkxFIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6IG51bGwsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJ0YXhvbm9teVZlcnNpb24iLCAiZGVub21pbmF0b3IiLCAiYnVja2V0cyJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogImNsYWltX3R5cGVfZGlzdHJpYnV0aW9uIiwKICAgICAgInByZXNlbnRhdGlvbiI6ICJDSEFSVCIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiQ0FURUdPUllfU0VSSUVTIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6ICJGSUxURVJFRF9ST1dTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIk4vQSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiAiU0VNQU5USUNfUEhBU0VfTk9UX0FWQUlMQUJMRSIsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJ2YWx1ZSJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogImRldGVjdGVkX2xhbmd1YWdlX2Rpc3RyaWJ1dGlvbiIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkNBVEVHT1JZX1NFUklFUyIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJOL0EiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogIlNFTUFOVElDX1BIQVNFX05PVF9BVkFJTEFCTEUiLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidmFsdWUiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJjdGFfZGlzdHJpYnV0aW9uIiwKICAgICAgInByZXNlbnRhdGlvbiI6ICJDSEFSVCIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiQ0FURUdPUllfU0VSSUVTIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6ICJGSUxURVJFRF9ST1dTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIk4vQSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiAiU0VNQU5USUNfUEhBU0VfTk9UX0FWQUlMQUJMRSIsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJ2YWx1ZSJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogInRvcGljX2Rpc3RyaWJ1dGlvbiIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkNBVEVHT1JZX1NFUklFUyIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJOL0EiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogIlNFTUFOVElDX1BIQVNFX05PVF9BVkFJTEFCTEUiLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidmFsdWUiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJkaXNjb3VudF9kaXN0cmlidXRpb24iLAogICAgICAicHJlc2VudGF0aW9uIjogIkNIQVJUIiwKICAgICAgInZhbHVlVHlwZSI6ICJDQVRFR09SWV9TRVJJRVMiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX1JPV1MiLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiTi9BIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6ICJTRU1BTlRJQ19QSEFTRV9OT1RfQVZBSUxBQkxFIiwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAidG9uZV9kaXN0cmlidXRpb24iLAogICAgICAicHJlc2VudGF0aW9uIjogIkNIQVJUIiwKICAgICAgInZhbHVlVHlwZSI6ICJDQVRFR09SWV9TRVJJRVMiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX1JPV1MiLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiTi9BIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6ICJTRU1BTlRJQ19QSEFTRV9OT1RfQVZBSUxBQkxFIiwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAidGl0bGVfZ3JhcGhlbWVfaGlzdG9ncmFtIiwKICAgICAgInByZXNlbnRhdGlvbiI6ICJDSEFSVCIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiSElTVE9HUkFNIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6ICJGSUxURVJFRF9ST1dTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsiYnVja2V0U2V0VmVyc2lvbiIsICJidWNrZXRzIiwgInVuZGVyZmxvdyIsICJvdmVyZmxvdyJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogImRlc2NyaXB0aW9uX2dyYXBoZW1lX2hpc3RvZ3JhbSIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkhJU1RPR1JBTSIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbImJ1Y2tldFNldFZlcnNpb24iLCAiYnVja2V0cyIsICJ1bmRlcmZsb3ciLCAib3ZlcmZsb3ciXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJleGFjdF9kdXBsaWNhdGVfcmF0ZSIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiS1BJIiwKICAgICAgInZhbHVlVHlwZSI6ICJSQVRFIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6ICJGSUxURVJFRF9ST1dTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidmFsdWUiLCAibnVtZXJhdG9yIiwgImRlbm9taW5hdG9yIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAibmVhcl9kdXBsaWNhdGVfcmF0ZSIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiS1BJIiwKICAgICAgInZhbHVlVHlwZSI6ICJSQVRFIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6ICJGSUxURVJFRF9ST1dTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidmFsdWUiLCAibnVtZXJhdG9yIiwgImRlbm9taW5hdG9yIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAiZWZmZWN0aXZlX3ZhcmlhbnRfY291bnQiLAogICAgICAicHJlc2VudGF0aW9uIjogIktQSSIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiU0NBTEFSIiwKICAgICAgImRlbm9taW5hdG9yQ29kZSI6IG51bGwsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIl0KICAgIH0sCiAgICB7CiAgICAgICJtZXRyaWNLZXkiOiAidG9wX2NsdXN0ZXJfc2hhcmUiLAogICAgICAicHJlc2VudGF0aW9uIjogIktQSSIsCiAgICAgICJ2YWx1ZVR5cGUiOiAiUkFURSIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJBVkFJTEFCTEUiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogbnVsbCwKICAgICAgInBheWxvYWRGaWVsZHMiOiBbInZhbHVlIiwgIm51bWVyYXRvciIsICJkZW5vbWluYXRvciJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogInNlbWFudGljX2NsdXN0ZXJfc2l6ZV9kaXN0cmlidXRpb24iLAogICAgICAicHJlc2VudGF0aW9uIjogIkNIQVJUIiwKICAgICAgInZhbHVlVHlwZSI6ICJISVNUT0dSQU0iLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX0NMVVNURVJTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsiYnVja2V0U2V0VmVyc2lvbiIsICJidWNrZXRzIiwgInVuZGVyZmxvdyIsICJvdmVyZmxvdyJdCiAgICB9LAogICAgewogICAgICAibWV0cmljS2V5IjogIm5vdF9ldmFsdWF0ZWRfZGltZW5zaW9uX2Rpc3RyaWJ1dGlvbiIsCiAgICAgICJwcmVzZW50YXRpb24iOiAiQ0hBUlQiLAogICAgICAidmFsdWVUeXBlIjogIkNBVEVHT1JZX1NFUklFUyIsCiAgICAgICJkZW5vbWluYXRvckNvZGUiOiAiRklMVEVSRURfUk9XUyIsCiAgICAgICJleHBlY3RlZFN0YXR1cyI6ICJOL0EiLAogICAgICAiZXhwZWN0ZWRSZWFzb25Db2RlIjogIlNFTUFOVElDX0RJTUVOU0lPTlNfTk9UX1JFR0lTVEVSRUQiLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidmFsdWUiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJoYXJkX2dhdGVfcnVsZV9kaXN0cmlidXRpb24iLAogICAgICAicHJlc2VudGF0aW9uIjogIkNIQVJUIiwKICAgICAgInZhbHVlVHlwZSI6ICJDQVRFR09SWV9TRVJJRVMiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX0ZJTkRJTkdTIiwKICAgICAgImV4cGVjdGVkU3RhdHVzIjogIkFWQUlMQUJMRSIsCiAgICAgICJleHBlY3RlZFJlYXNvbkNvZGUiOiBudWxsLAogICAgICAicGF5bG9hZEZpZWxkcyI6IFsidGF4b25vbXlWZXJzaW9uIiwgImRlbm9taW5hdG9yIiwgImJ1Y2tldHMiXQogICAgfSwKICAgIHsKICAgICAgIm1ldHJpY0tleSI6ICJvdXRsaWVyX3Jvd3MiLAogICAgICAicHJlc2VudGF0aW9uIjogIlRBQkxFIiwKICAgICAgInZhbHVlVHlwZSI6ICJUQUJMRV9SRUZFUkVOQ0UiLAogICAgICAiZGVub21pbmF0b3JDb2RlIjogIkZJTFRFUkVEX1JPV1MiLAogICAgICAiZXhwZWN0ZWRTdGF0dXMiOiAiQVZBSUxBQkxFIiwKICAgICAgImV4cGVjdGVkUmVhc29uQ29kZSI6IG51bGwsCiAgICAgICJwYXlsb2FkRmllbGRzIjogWyJ0YWJsZVVybCIsICJzdGFibGVTb3J0IiwgInRvdGFsUm93Q291bnQiXQogICAgfQogIF0sCiAgImtub3duRXhhY3RJbml0aWFsVmFsdWVzIjogewogICAgImJhdGNoX3N5c3RlbV92ZXJkaWN0IjogewogICAgICAidmFsdWUiOiAiQkxPQ0siCiAgICB9LAogICAgImJhdGNoX2VmZmVjdGl2ZV92ZXJkaWN0IjogewogICAgICAidmFsdWUiOiAiQkxPQ0siCiAgICB9LAogICAgInRvdGFsX3Jvd3MiOiB7CiAgICAgICJ2YWx1ZSI6IDMwCiAgICB9LAogICAgImV4YWN0X2R1cGxpY2F0ZV9yYXRlIjogewogICAgICAidmFsdWUiOiAwLjA2NjcsCiAgICAgICJudW1lcmF0b3IiOiAyLAogICAgICAiZGVub21pbmF0b3IiOiAzMAogICAgfSwKICAgICJlZmZlY3RpdmVfdmFyaWFudF9jb3VudCI6IHsKICAgICAgInZhbHVlIjogMi43MTEKICAgIH0sCiAgICAibmVhcl9kdXBsaWNhdGVfcmF0ZSI6IHsKICAgICAgInZhbHVlIjogMC43NjY3LAogICAgICAibnVtZXJhdG9yIjogMjMsCiAgICAgICJkZW5vbWluYXRvciI6IDMwCiAgICB9LAogICAgInRvcF9jbHVzdGVyX3NoYXJlIjogewogICAgICAidmFsdWUiOiAwLjc2NjcsCiAgICAgICJudW1lcmF0b3IiOiAyMywKICAgICAgImRlbm9taW5hdG9yIjogMzAKICAgIH0KICB9LAogICJzdGF0ZUhhc2hDb250cmFjdCI6IHsKICAgICJzY2hlbWFWZXJzaW9uIjogInB1c2gtcXVhbGl0eS1kYXNoYm9hcmQtc3RhYmxlLXN0YXRlLWhhc2gtdjEiLAogICAgImxpdmVTZW1hbnRpY1ZhcmlhbnRNZXRyaWNLZXlzIjogWwogICAgICAiZmluZGluZ19zZXZlcml0eV9kaXN0cmlidXRpb24iLAogICAgICAiaXNzdWVfY29kZV9kaXN0cmlidXRpb24iCiAgICBdCiAgfSwKICAic3RhdGVzIjogewogICAgImluaXRpYWwiOiB7CiAgICAgICJjYXB0dXJlU3RhdGUiOiAiVkVSSUZJRUQiLAogICAgICAic3RhYmxlTWV0cmljc0Nhbm9uaWNhbFNoYTI1NiI6ICJjZGRhYWQzNDljZWM3ZjZmZTUzZGJlMTBmNTQ5MmExMDAzODcyOTliODcyMTk0ZTRmMWUyN2IxMDJkOGYxOWY0IiwKICAgICAgInJlcXVpcmVkRXZpZGVuY2VGaWVsZHMiOiBbCiAgICAgICAgInNuYXBzaG90VG9rZW5IYXNoIiwKICAgICAgICAiZXRhZyIsCiAgICAgICAgInJ1bkRlY2lzaW9uVmVyc2lvbiIsCiAgICAgICAgInJldmlld0N1dG9mZiIsCiAgICAgICAgImRhdGFXYXRlcm1hcmsiLAogICAgICAgICJjb25maWdGaW5nZXJwcmludCIsCiAgICAgICAgImZpbHRlcnNGaW5nZXJwcmludCIsCiAgICAgICAgInBvcHVsYXRpb25GaW5nZXJwcmludCIsCiAgICAgICAgIm1ldHJpY3MiCiAgICAgIF0KICAgIH0sCiAgICAicG9zdFJldmlldyI6IHsKICAgICAgImNhcHR1cmVTdGF0ZSI6ICJWRVJJRklFRCIsCiAgICAgICJkZWNpc2lvblZlcnNpb25EZWx0YSI6IDEsCiAgICAgICJzdGFibGVNZXRyaWNzQ2Fub25pY2FsU2hhMjU2IjogImRlNjNlOWM3ZGFlNzdlMTFmODhiZTM1ZDdlYWVmMmY5ODM2ODhhNTM1ZGMxYjViOTU1Y2FiYjI1ZTcwNmEwM2UiLAogICAgICAiZXhwZWN0ZWRDaGFuZ2VkTWV0cmljS2V5cyI6IFsKICAgICAgICAicmV2aWV3X3Jvd3MiLAogICAgICAgICJibG9ja2VkX3Jvd3MiLAogICAgICAgICJyb3dfdmVyZGljdF9kaXN0cmlidXRpb24iCiAgICAgIF0sCiAgICAgICJleHBlY3RlZEludmFyaWFudE1ldHJpY0tleXMiOiBbCiAgICAgICAgImJhdGNoX3N5c3RlbV92ZXJkaWN0IiwKICAgICAgICAiYmF0Y2hfZWZmZWN0aXZlX3ZlcmRpY3QiLAogICAgICAgICJiYXRjaF9xdWFsaXR5X3Njb3JlIiwKICAgICAgICAidG90YWxfcm93cyIsCiAgICAgICAgInJlYWR5X3Jvd3MiLAogICAgICAgICJzb2Z0X3Njb3JlX3F1YW50aWxlcyIsCiAgICAgICAgInNvZnRfc2NvcmVfaGlzdG9ncmFtIiwKICAgICAgICAidGl0bGVfZ3JhcGhlbWVfaGlzdG9ncmFtIiwKICAgICAgICAiZGVzY3JpcHRpb25fZ3JhcGhlbWVfaGlzdG9ncmFtIiwKICAgICAgICAiZXhhY3RfZHVwbGljYXRlX3JhdGUiLAogICAgICAgICJuZWFyX2R1cGxpY2F0ZV9yYXRlIiwKICAgICAgICAiZWZmZWN0aXZlX3ZhcmlhbnRfY291bnQiLAogICAgICAgICJ0b3BfY2x1c3Rlcl9zaGFyZSIsCiAgICAgICAgInNlbWFudGljX2NsdXN0ZXJfc2l6ZV9kaXN0cmlidXRpb24iLAogICAgICAgICJoYXJkX2dhdGVfcnVsZV9kaXN0cmlidXRpb24iCiAgICAgIF0KICAgIH0KICB9LAogICJ1aUNvbnRyYWN0IjogewogICAgInJlcXVpcmVkUHJlc2VudGF0aW9uTW9kZXMiOiBbIktQSSIsICJDSEFSVCIsICJUQUJMRSIsICJOL0EiLCAiRU1QVFkiXSwKICAgICJyZXF1aXJlZE9wZXJhdGlvbmFsR3JvdXBzIjogWwogICAgICAiVEhST1VHSFBVVCIsCiAgICAgICJVUExPQURfUFJFRkxJR0hUIiwKICAgICAgIkxBVEVOQ1kiLAogICAgICAiRkFJTFVSRVMiLAogICAgICAiUVVFVUUiLAogICAgICAiTExNIiwKICAgICAgIkNBQ0hFIiwKICAgICAgIlJFVklFV19CTE9DSyIsCiAgICAgICJST1dfUkVFVkFMVUFUSU9OIiwKICAgICAgIkNPUlJFQ1RFRF9SVU5TIiwKICAgICAgIkRBU0hCT0FSRF9IRUFMVEgiCiAgICBdLAogICAgImZvcmJpZGRlblZpc3VhbGl6YXRpb25LaW5kcyI6IFsKICAgICAgImdhdWdlIiwKICAgICAgInJhZGFyIiwKICAgICAgInBpZSIsCiAgICAgICIzZCIsCiAgICAgICJ3b3JkLWNsb3VkIgogICAgXQogIH0sCiAgInByaXZhY3lDb250cmFjdCI6IHsKICAgICJmb3JiaWRkZW5SYXdWYWx1ZXMiOiBbCiAgICAgICJkYXNoYm9hcmQtMDEyIiwKICAgICAgImRhc2hib2FyZC0wMTRAZXhhbXBsZS5pbnZhbGlkIiwKICAgICAgIis3IDk5OSAwMDAtMDAtMTMiCiAgICBdLAogICAgInNuYXBzaG90VG9rZW5NYXlBcHBlYXJJbiI6IFsiWC1QdXNoLVNuYXBzaG90LVRva2VuIl0sCiAgICAic25hcHNob3RUb2tlbk11c3ROb3RBcHBlYXJJbiI6IFsKICAgICAgInVybCIsCiAgICAgICJ2aXNpYmxlVGV4dCIsCiAgICAgICJjaGFydExhYmVsIiwKICAgICAgImNoYXJ0VG9vbHRpcCIsCiAgICAgICJvcGVyYXRpb25hbERpbWVuc2lvbiIKICAgIF0KICB9Cn0K', 'base64').toString('utf8'),
) as ExpectedManifest;
let projectId = '';
let compatibleProfile: PushQualityRuntimeProfile | null = null;
let incompatibleProfile: PushQualityRuntimeProfile | null = null;
const profileLabel = (name: string, version: number) => (
  `${name} · v${version}`
);

test.describe.configure({ mode: 'serial' });
test.skip(
  !enabled,
  'Set PUSH_QUALITY_E2E_ENABLED=true after provisioning the 8080 contour.',
);

test(
  'DOD-MVP-18 keeps product metrics, drill-down and export on one snapshot',
  async ({ page, baseURL }, testInfo) => {
    test.setTimeout(30 * 60_000);
    expect(baseURL).toBe(expectedBaseUrl);
    expect(expectedManifest.schemaVersion)
      .toBe('push-quality-dashboard-expected-metrics-v2');
    expect(expectedManifest.stateHashContract.schemaVersion)
      .toBe('push-quality-dashboard-stable-state-hash-v1');
    expect(expectedManifest.fixtureSha256).toBe(sha256(fixture.buffer));
    const password = readFileSync(passwordPath, 'utf8').trim();
    expect(password.length).toBeGreaterThanOrEqual(40);
    const diagnostics = observeDiagnostics(page);

    let mainRun: RunStatus | null = null;
    let compatibleRun: RunStatus | null = null;
    let incompatibleRun: RunStatus | null = null;
    let initialEvidence: DashboardEvidence | null = null;
    let postReviewEvidence: DashboardEvidence | null = null;
    let reviewResult: Record<string, unknown> | null = null;
    let staleRows: RowsResponse | null = null;
    let trends: TrendResponse | null = null;
    let operational: OperationalDashboardResponse | null = null;

    try {
      await login(page, password);
      const runtime = await loadPushQualityRuntime(page);
      projectId = requirePushQualityProject(
        runtime,
        'PCQG E2E Project A',
      ).id;
      compatibleProfile = requirePushQualityProfile(
        runtime,
        profile => profile.projectId === projectId
          && profile.name === expectedManifest.profileContract.compatibleProfileName
          && profile.version === expectedManifest.profileContract.compatibleProfileVersion,
        expectedManifest.profileContract.compatibleProfileName,
      );
      incompatibleProfile = requirePushQualityProfile(
        runtime,
        profile => profile.projectId === projectId
          && profile.name === expectedManifest.profileContract.incompatibleProfileName
          && profile.version === expectedManifest.profileContract.incompatibleProfileVersion,
        expectedManifest.profileContract.incompatibleProfileName,
      );
      expect(projectId).toMatch(/^[0-9a-f-]{36}$/i);
      expect(compatibleProfile).toMatchObject({
        name: expectedManifest.profileContract.compatibleProfileName,
        version: expectedManifest.profileContract.compatibleProfileVersion,
      });
      expect(incompatibleProfile).toMatchObject({
        name: expectedManifest.profileContract.incompatibleProfileName,
        version: expectedManifest.profileContract.incompatibleProfileVersion,
      });
      mainRun = await createCompletedRun(
        page,
        expectedManifest.profileContract.compatibleProfileName,
        expectedManifest.profileContract.compatibleProfileVersion,
      );

      initialEvidence = await refreshAndCaptureDashboard(
        page,
        mainRun.runId,
      );
      assertDashboardContract(initialEvidence, expectedManifest);
      await assertProductMetricUi(
        page,
        initialEvidence.dashboard,
        expectedManifest,
      );
      await attachExactStateCandidate(
        testInfo,
        'initial',
        initialEvidence,
        expectedManifest.states.initial,
        expectedManifest,
      );

      const dashboardRequestsBeforePaging = dashboardRequests(page);
      const pageTwoResponse = page.waitForResponse(response => (
        isRowsResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.get('page') === '1'
      ));
      await page.getByRole('button', { name: 'Далее' }).click();
      expect((await pageTwoResponse).status()).toBe(200);
      await expect(page.getByRole('rowheader', {
        name: '#26',
        exact: true,
      })).toBeVisible();
      expect(dashboardRequests(page)).toBe(dashboardRequestsBeforePaging);
      await page.getByRole('button', { name: 'Назад' }).click();
      await expect(page.getByRole('rowheader', {
        name: '#1',
        exact: true,
      })).toBeVisible();

      const normalizedFilterResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.get('language') === 'ru'
      ));
      await page.getByRole('combobox', {
        name: 'Системный вердикт',
        exact: true,
      })
        .selectOption('BLOCK');
      await page.getByRole('combobox', {
        name: 'Критичность',
        exact: true,
      })
        .selectOption('CRITICAL');
      await page.getByRole('textbox', {
        name: 'Язык',
        exact: true,
      }).fill(' RU ');
      await page.getByRole('textbox', {
        name: 'Идентификатор кластера',
        exact: true,
      }).fill('30000000-0000-0000-0000-000000000000');
      await page.getByRole('button', { name: 'Применить фильтры' }).click();
      const filteredHttp = await normalizedFilterResponse;
      expect(filteredHttp.request().headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);
      const filteredDashboard =
        await filteredHttp.json() as DashboardResponse;
      expect(filteredDashboard.runDecisionVersion)
        .toBe(initialEvidence.dashboard.runDecisionVersion);
      expect(filteredDashboard.filteredPopulation).toBe(0);
      expect(filteredDashboard.metrics.some(metric => metric.status === 'EMPTY'))
        .toBe(true);
      expect(filteredDashboard.metrics.some(metric => metric.status === 'N/A'))
        .toBe(true);
      expect(page.url()).toContain('systemVerdict=BLOCK');
      expect(page.url()).toContain('severity=CRITICAL');
      expect(page.url()).toContain('language=ru');
      expect(page.url()).toContain(
        'clusterId=30000000-0000-0000-0000-000000000000',
      );
      expect(page.url()).not.toContain(initialEvidence.dashboard.snapshotToken);

      const resetResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).search === ''
      ));
      await page.getByRole('button', { name: 'Сбросить' }).click();
      const resetDashboard =
        await (await resetResponse).json() as DashboardResponse;
      expect(resetDashboard.snapshotToken)
        .toBe(initialEvidence.dashboard.snapshotToken);

      const reviewRow = page.getByRole('rowheader', {
        name: `#${expectedManifest.snapshotContract.reviewRowNumber}`,
        exact: true,
      }).locator('..');
      await expect(reviewRow).toBeVisible();
      const rowLink = reviewRow.getByRole('link', {
        name: 'Открыть оценку',
      });
      const rowHref = await rowLink.getAttribute('href');
      expect(rowHref).toMatch(
        new RegExp(`/push-quality/${mainRun.runId}/rows/[0-9a-f-]{36}$`, 'i'),
      );
      const reviewPage = await page.context().newPage();
      await reviewPage.goto(rowHref!);
      await expect(reviewPage.getByRole('heading', { name: /^Строка #15/ }))
        .toBeVisible();
      await reviewPage.getByRole('textbox', {
        name: 'Обоснование решения',
        exact: true,
      }).fill(
        'DOD-MVP-18: блокировка REVIEW-строки для проверки версии снимка.',
      );
      const reviewResponse = reviewPage.waitForResponse(response => (
        response.request().method() === 'POST'
        && new URL(response.url()).pathname.endsWith('/review')
      ));
      const blockRow = reviewPage.getByRole('button', {
        name: 'Заблокировать строку',
      });
      await expect(blockRow).toBeEnabled();
      await blockRow.click();
      const reviewHttp = await reviewResponse;
      expect(reviewHttp.status()).toBe(200);
      reviewResult = await reviewHttp.json() as Record<string, unknown>;
      expect(reviewResult).toMatchObject({
        action: expectedManifest.snapshotContract.reviewAction,
        effectiveVerdict: 'BLOCK',
      });
      expect(reviewResult.previousEffectiveVerdict).not.toBe('BLOCK');
      await reviewPage.close();

      const stalePageResponse = page.waitForResponse(response => (
        isRowsResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.get('page') === '1'
      ));
      await page.getByRole('button', { name: 'Далее' }).click();
      const staleRowsHttp = await stalePageResponse;
      expect(staleRowsHttp.request().headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);
      staleRows = await staleRowsHttp.json() as RowsResponse;
      expect(staleRows.runDecisionVersion)
        .toBe(initialEvidence.dashboard.runDecisionVersion);
      expect(staleRows.isCurrent).toBe(false);
      await expect(page.locator('[data-push-stale-snapshot-banner]'))
        .toBeVisible();

      const verdictChart = page.locator('article', {
        has: page.locator('code', {
          hasText: 'row_verdict_distribution',
        }),
      });
      await verdictChart.locator('summary').click();
      const anchoredDrilldownResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).searchParams.has('effectiveVerdict')
      ));
      await verdictChart.getByRole('button', { name: 'Открыть' }).first()
        .press('Enter');
      const anchoredHttp = await anchoredDrilldownResponse;
      expect(anchoredHttp.request().headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);
      const anchoredDashboard =
        await anchoredHttp.json() as DashboardResponse;
      expect(anchoredDashboard.runDecisionVersion)
        .toBe(initialEvidence.dashboard.runDecisionVersion);
      expect(anchoredDashboard.isCurrent).toBe(false);
      await expect(page.getByText(/Доступна новая версия решения/))
        .toBeVisible();

      const oldUnfilteredResponse = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).search === ''
      ));
      await page.getByRole('button', { name: 'Сбросить' }).click();
      expect((await oldUnfilteredResponse).request()
        .headers()['x-push-snapshot-token'])
        .toBe(initialEvidence.dashboard.snapshotToken);

      const postReviewHttpPromise = page.waitForResponse(response => (
        isDashboardResponse(response, mainRun!.runId)
        && new URL(response.url()).search === ''
      ));
      await page.getByRole('button', { name: 'Обновить снимок' }).click();
      const postReviewHttp = await postReviewHttpPromise;
      expect(postReviewHttp.request().headers()['x-push-snapshot-token'])
        .toBeUndefined();
      postReviewEvidence = {
        etag: postReviewHttp.headers().etag ?? '',
        dashboard: await postReviewHttp.json() as DashboardResponse,
      };
      expect(postReviewEvidence.dashboard.runDecisionVersion).toBe(
        initialEvidence.dashboard.runDecisionVersion
        + expectedManifest.states.postReview.decisionVersionDelta,
      );
      expect(postReviewEvidence.dashboard.snapshotToken)
        .not.toBe(initialEvidence.dashboard.snapshotToken);
      assertExpectedReviewChanges(
        initialEvidence.dashboard,
        postReviewEvidence.dashboard,
        expectedManifest.states.postReview,
      );
      await attachExactStateCandidate(
        testInfo,
        'post-review',
        postReviewEvidence,
        expectedManifest.states.postReview,
        expectedManifest,
      );

      await page.getByRole('button', { name: 'Новый файл' }).click();
      compatibleRun = await createCompletedRun(
        page,
        expectedManifest.profileContract.compatibleProfileName,
        expectedManifest.profileContract.compatibleProfileVersion,
      );
      await page.getByRole('button', { name: 'Новый файл' }).click();
      incompatibleRun = await createCompletedRun(
        page,
        expectedManifest.profileContract.incompatibleProfileName,
        expectedManifest.profileContract.incompatibleProfileVersion,
      );

      const trendResponsePromise = page.waitForResponse(response => (
        response.status() === 200
        && new URL(response.url()).pathname ===
          `/api/v1/projects/${projectId}/push-evaluations/trends`
      ));
      await page.goto(
        `/ai-agent-testing/push-quality/${mainRun.runId}`,
      );
      trends = await (await trendResponsePromise).json() as TrendResponse;
      const expectedTrendRunIds = new Set([
        mainRun.runId,
        compatibleRun.runId,
        incompatibleRun.runId,
      ]);
      const relevantTrendPoints = trends.points.filter(point => (
        expectedTrendRunIds.has(point.runId)
      ));
      expect(new Set(relevantTrendPoints.map(point => point.runId)))
        .toEqual(expectedTrendRunIds);
      expect(new Set(relevantTrendPoints.map(point => point.segment)).size)
        .toBe(2);
      const mainPoint = relevantTrendPoints.find(
        point => point.runId === mainRun!.runId,
      );
      const compatiblePoint = relevantTrendPoints.find(
        point => point.runId === compatibleRun!.runId,
      );
      const incompatiblePoint = relevantTrendPoints.find(
        point => point.runId === incompatibleRun!.runId,
      );
      expect(mainPoint).toBeDefined();
      expect(compatiblePoint).toBeDefined();
      expect(incompatiblePoint).toBeDefined();
      expect(compatiblePoint!.configFingerprint)
        .toBe(mainPoint!.configFingerprint);
      expect(compatiblePoint!.segment).toBe(mainPoint!.segment);
      expect(incompatiblePoint!.configFingerprint)
        .not.toBe(mainPoint!.configFingerprint);
      expect(incompatiblePoint!.segment).not.toBe(mainPoint!.segment);
      await expect(page.getByText(/несовместим.*сегмент/i)).toBeVisible();

      const currentMain = await refreshAndCaptureDashboard(
        page,
        mainRun.runId,
      );
      const exportRequestPromise = page.waitForRequest(request => (
        request.method() === 'GET'
        && new URL(request.url()).pathname ===
          `/api/v1/push-evaluations/${mainRun!.runId}/export`
      ));
      const downloadPromise = page.waitForEvent('download');
      await page.getByRole('button', {
        name: 'Скачать текущую выборку',
      }).click();
      const [exportRequest, download] = await Promise.all([
        exportRequestPromise,
        downloadPromise,
      ]);
      expect(exportRequest.headers()['x-push-snapshot-token'])
        .toBe(currentMain.dashboard.snapshotToken);
      expect(download.suggestedFilename()).toMatch(/\.csv$/i);

      const operationsResponsePromise = page.waitForResponse(response => (
        response.status() === 200
        && new URL(response.url()).pathname ===
          `/api/v1/projects/${projectId}/push-quality/operations`
      ));
      await page.getByRole('link', {
        name: 'Открыть операционный дашборд',
      }).click();
      operational = await (
        await operationsResponsePromise
      ).json() as OperationalDashboardResponse;
      expect(operational.registeredGroupCount).toBe(11);
      expect(operational.presentedGroupCount).toBe(11);
      expect(operational.groups.map(group => group.groupKey))
        .toEqual(expectedManifest.uiContract.requiredOperationalGroups);
      await expect(
        page.locator('[data-push-operational-dashboard]')
          .getByText('11/11', { exact: true }),
      ).toBeVisible();
      assertPrivacySafe(
        JSON.stringify(operational),
        expectedManifest.privacyContract.forbiddenRawValues,
      );
      assertPrivacySafe(
        await page.locator('[data-push-operational-dashboard]').innerText(),
        expectedManifest.privacyContract.forbiddenRawValues,
      );

      expect(diagnostics).toEqual([]);
      await testInfo.attach('dod-mvp-18-evidence', {
        contentType: 'application/json',
        body: Buffer.from(JSON.stringify({
          fixture: fixtureName,
          mainRun,
          compatibleRun,
          incompatibleRun,
          initial: evidenceSummary(initialEvidence),
          reviewResult,
          staleRows,
          postReview: evidenceSummary(postReviewEvidence),
          trendSegments: [...new Set(
            trends.points.map(point => point.segment),
          )],
          operationalGroups:
            operational.groups.map(group => group.groupKey),
          diagnostics,
        }, null, 2)),
      });
    } catch (error) {
      await page.screenshot({
        path: testInfo.outputPath('dod-mvp-18-failure.png'),
        fullPage: true,
      });
      await testInfo.attach('dod-mvp-18-partial-evidence', {
        contentType: 'application/json',
        body: Buffer.from(JSON.stringify({
          mainRun,
          compatibleRun,
          incompatibleRun,
          initial: evidenceSummary(initialEvidence),
          reviewResult,
          staleRows,
          postReview: evidenceSummary(postReviewEvidence),
          trends,
          operational,
          diagnostics,
        }, null, 2)),
      });
      throw error;
    }
  },
);

async function login(page: Page, password: string) {
  await page.goto('/login?returnTo=%2Fai-agent-testing%2Fpush-quality');
  await page.getByLabel('Логин', { exact: true }).fill('pcqg-e2e-user-a');
  await page.getByRole('textbox', { name: 'Пароль' }).fill(password);
  await page.getByRole('button', { name: 'Войти' }).click();
  await expect(page).toHaveURL(
    `${expectedBaseUrl}/ai-agent-testing/push-quality`,
    { timeout: 30_000 },
  );
  await expect(page.getByRole('heading', {
    name: 'Аудит push-контента',
  })).toBeVisible();
}

async function createCompletedRun(
  page: Page,
  profileName: string,
  profileVersion: number,
): Promise<RunStatus> {
  await expect(page.getByRole('button', {
    name: 'Загрузить файлы',
    exact: true,
  })).toBeEnabled();
  const uploadResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname ===
      `/api/v1/projects/${projectId}/push-evaluations`
  ));
  await page.locator('input[type="file"]').setInputFiles(fixture);
  const uploadedHttp = await uploadResponse;
  expect(uploadedHttp.status()).toBe(201);
  const uploaded = await uploadedHttp.json() as RunStatus;
  expect(uploaded).toMatchObject({
    projectId,
    status: 'UPLOADED',
    sourceSha256: expectedManifest.fixtureSha256,
    totalRows: expectedManifest.snapshotContract.totalPopulation,
  });
  await page.getByRole('combobox', {
    name: 'Профиль оценки',
    exact: true,
  }).selectOption({
    label: profileLabel(profileName, profileVersion),
  });

  const startResponse = page.waitForResponse(response => (
    response.request().method() === 'POST'
    && new URL(response.url()).pathname ===
      `/api/v1/push-evaluations/${uploaded.runId}/start`
  ));
  await page.getByRole('button', { name: 'Запустить аудит' }).click();
  expect((await startResponse).status()).toBe(202);
  const completed = await waitForCompletedRun(page, uploaded.runId);
  await expect(page.getByRole('heading', {
    name: 'Качество push-контента',
  })).toBeVisible({ timeout: 60_000 });
  return completed;
}

async function waitForCompletedRun(
  page: Page,
  runId: string,
): Promise<RunStatus> {
  let latest: RunStatus | null = null;
  await expect.poll(
    async () => {
      latest = await page.evaluate(async path => {
        const response = await fetch(path, {
          credentials: 'same-origin',
          headers: { Accept: 'application/json' },
        });
        if (!response.ok) {
          throw new Error(`Run status returned HTTP ${response.status}`);
        }
        return await response.json() as RunStatus;
      }, `/api/v1/push-evaluations/${runId}`);
      if (['FAILED', 'CANCELLED', 'PARTIAL'].includes(latest.status)) {
        throw new Error(
          `Run ${runId} reached ${latest.status}: `
          + `${latest.failureCode ?? 'NO_FAILURE_CODE'}`,
        );
      }
      return latest.status;
    },
    {
      timeout: 8 * 60_000,
      intervals: [1_000, 2_000, 2_000, 5_000],
    },
  ).toBe('COMPLETED');
  expect(latest).not.toBeNull();
  expect(latest!).toMatchObject({
    runId,
    status: 'COMPLETED',
    processedRows: expectedManifest.snapshotContract.totalPopulation,
    totalRows: expectedManifest.snapshotContract.totalPopulation,
    progress: 1,
    partialFailure: false,
  });
  return latest!;
}

async function refreshAndCaptureDashboard(
  page: Page,
  runId: string,
): Promise<DashboardEvidence> {
  const responsePromise = page.waitForResponse(response => (
    isDashboardResponse(response, runId)
    && new URL(response.url()).search === ''
  ));
  const refreshButton = page.getByRole('button', {
    name: 'Обновить снимок',
    exact: true,
  });
  await refreshButton.click();
  const response = await responsePromise;
  expect(response.status()).toBe(200);
  await expect(refreshButton).toBeEnabled();
  return {
    etag: response.headers().etag ?? '',
    dashboard: await response.json() as DashboardResponse,
  };
}

function assertDashboardContract(
  evidence: DashboardEvidence,
  manifest: ExpectedManifest,
) {
  const dashboard = evidence.dashboard;
  expect(evidence.etag).toMatch(/^"push-dashboard-[0-9a-f]{32}"$/);
  expect(dashboard.snapshotToken.length).toBeGreaterThan(40);
  expect(dashboard.registeredMetricCount)
    .toBe(manifest.snapshotContract.registeredMetricCount);
  expect(dashboard.metrics).toHaveLength(
    manifest.snapshotContract.registeredMetricCount,
  );
  expect(dashboard.totalPopulation)
    .toBe(manifest.snapshotContract.totalPopulation);
  expect(dashboard.filteredPopulation)
    .toBe(manifest.snapshotContract.totalPopulation);
  expect(dashboard.configFingerprint).toMatch(/^[0-9a-f]{64}$/);
  expect(dashboard.metrics.every(metric => (
    metric.configFingerprint === dashboard.configFingerprint
  ))).toBe(true);
  expect(dashboard.isCurrent).toBe(true);
  expect(new Set(dashboard.metrics.map(metric => metric.metricKey)).size)
    .toBe(dashboard.metrics.length);
  expect(dashboard.metrics.map(metric => metric.metricKey))
    .toEqual(manifest.metricCatalog.map(metric => metric.metricKey));

  for (const contract of manifest.metricCatalog) {
    const metric = requireMetric(dashboard, contract.metricKey);
    expect(metric.valueType, contract.metricKey).toBe(contract.valueType);
    expect(metric.denominatorCode, contract.metricKey)
      .toBe(contract.denominatorCode);
    expect(metric.status, contract.metricKey).toBe(contract.expectedStatus);
    expect(metric.reasonCode, contract.metricKey)
      .toBe(contract.expectedReasonCode);
    for (const field of contract.payloadFields) {
      expect(
        Object.prototype.hasOwnProperty.call(metric, field),
        `${contract.metricKey}.${field}`,
      ).toBe(true);
    }
  }

  for (const [metricKey, expected] of Object.entries(
    manifest.knownExactInitialValues,
  )) {
    expect(requireMetric(dashboard, metricKey)).toMatchObject(expected);
  }
  expect(requireMetric(dashboard, 'ready_rows').value as number
    + (requireMetric(dashboard, 'review_rows').value as number)
    + (requireMetric(dashboard, 'blocked_rows').value as number))
    .toBe(manifest.snapshotContract.totalPopulation);
  assertPrivacySafe(
    JSON.stringify(dashboard),
    manifest.privacyContract.forbiddenRawValues,
  );
}

async function assertProductMetricUi(
  page: Page,
  dashboard: DashboardResponse,
  manifest: ExpectedManifest,
) {
  const productDashboard = page.locator(
    'section[aria-labelledby="push-metrics-title"]',
  );
  await expect(productDashboard.getByText(
    `Покрытие: ${manifest.snapshotContract.registeredMetricCount}/`
      + manifest.snapshotContract.registeredMetricCount,
    { exact: false },
  )).toBeVisible();
  await expect(productDashboard.locator('[data-push-hard-gate-banner]'))
    .toBeVisible();
  const registry = productDashboard.getByText(
    `Все ключи метрик (${manifest.snapshotContract.registeredMetricCount})`,
  );
  await registry.click();
  const registryTable = productDashboard.getByRole('table', {
    name: 'Полный реестр продуктовых метрик текущего снимка',
  });
  await expect(registryTable.getByRole('row')).toHaveCount(
    manifest.snapshotContract.registeredMetricCount + 1,
  );

  const chartMetrics = manifest.metricCatalog.filter(contract => {
    const metric = requireMetric(dashboard, contract.metricKey);
    return contract.presentation === 'CHART'
      && (metric.status === 'AVAILABLE' || metric.status === 'PARTIAL')
      && Array.isArray(metric.buckets)
      && metric.buckets.length > 0;
  });
  await expect(productDashboard.getByRole('img')).toHaveCount(
    chartMetrics.length,
  );
  for (const contract of chartMetrics) {
    const metric = requireMetric(dashboard, contract.metricKey);
    const chart = productDashboard.locator('article', {
      has: page.locator('code', {
        hasText: contract.metricKey,
      }),
    });
    await expect(chart).toBeVisible();
    await chart.locator('summary').click();
    const table = chart.getByRole('table');
    await expect(table.locator('tbody tr')).toHaveCount(
      (metric.buckets as unknown[]).length,
    );
  }
  await expect(productDashboard.getByText(
    /p10 .*p50 .*p90/,
  )).toBeVisible();
  await expect(productDashboard.getByRole('table', {
    name: 'Недоступные, пустые и частичные продуктовые метрики',
  })).toBeVisible();
  const bodyText = (await productDashboard.innerText()).toLowerCase();
  for (const forbidden of manifest.uiContract.forbiddenVisualizationKinds) {
    const escapedKind = forbidden.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const standaloneKind = new RegExp(
      `(?:^|[^\\p{L}\\p{N}])${escapedKind}(?:$|[^\\p{L}\\p{N}])`,
      'u',
    );
    expect(bodyText).not.toMatch(standaloneKind);
  }
}

function assertExpectedReviewChanges(
  initial: DashboardResponse,
  postReview: DashboardResponse,
  state: ExactState,
) {
  for (const metricKey of state.expectedChangedMetricKeys ?? []) {
    expect(
      canonicalMetric(requireMetric(postReview, metricKey), metricKey),
      `${metricKey} must change after BLOCK_ROW`,
    ).not.toEqual(
      canonicalMetric(requireMetric(initial, metricKey), metricKey),
    );
  }
  for (const metricKey of state.expectedInvariantMetricKeys ?? []) {
    expect(
      canonicalMetric(requireMetric(postReview, metricKey), metricKey),
      `${metricKey} must remain invariant after BLOCK_ROW`,
    ).toEqual(
      canonicalMetric(requireMetric(initial, metricKey), metricKey),
    );
  }
}

async function attachExactStateCandidate(
  testInfo: TestInfo,
  name: string,
  evidence: DashboardEvidence,
  state: ExactState,
  manifest: ExpectedManifest,
) {
  const liveSemanticVariantMetricKeys = new Set(
    manifest.stateHashContract.liveSemanticVariantMetricKeys,
  );
  const stableMetrics = evidence.dashboard.metrics
    .filter(metric => !liveSemanticVariantMetricKeys.has(metric.metricKey))
    .map(metric => (
      canonicalMetric(metric, metric.metricKey)
    ));
  const stableMetricsCanonicalSha256 = sha256(
    Buffer.from(JSON.stringify(stableMetrics)),
  );
  if (state.captureState === 'VERIFIED') {
    expect(stableMetricsCanonicalSha256)
      .toBe(state.stableMetricsCanonicalSha256);
    return;
  }
  testInfo.annotations.push({
    type: 'live-capture-pending',
    description: `${name}: promote attached exact metrics after review`,
  });
  await testInfo.attach(`dod-mvp-18-${name}-exact-metrics-candidate`, {
    contentType: 'application/json',
    body: Buffer.from(JSON.stringify({
      schemaVersion: manifest.schemaVersion,
      state: name,
      snapshotTokenHash: sha256(evidence.dashboard.snapshotToken),
      etag: evidence.etag,
      runDecisionVersion: evidence.dashboard.runDecisionVersion,
      reviewCutoff: evidence.dashboard.reviewCutoff,
      dataWatermark: evidence.dashboard.dataWatermark,
      configFingerprint: evidence.dashboard.configFingerprint,
      filtersFingerprint: evidence.dashboard.filtersFingerprint,
      stableMetricsCanonicalSha256,
      stableMetrics,
      liveSemanticVariantMetrics: evidence.dashboard.metrics
        .filter(metric => liveSemanticVariantMetricKeys.has(metric.metricKey))
        .map(metric => canonicalMetric(metric, metric.metricKey)),
    }, null, 2)),
  });
}

function canonicalMetric(
  metric: MetricResult,
  metricKey: string,
): Record<string, unknown> {
  const contract = expectedManifest.metricCatalog.find(
    candidate => candidate.metricKey === metricKey,
  );
  if (!contract) throw new Error(`Unknown expected metric ${metricKey}`);
  const result: Record<string, unknown> = {
    metricKey: metric.metricKey,
    valueType: metric.valueType,
    status: metric.status,
    totalPopulation: metric.totalPopulation,
    eligiblePopulation: metric.eligiblePopulation,
    evaluatedPopulation: metric.evaluatedPopulation,
    denominatorCode: metric.denominatorCode,
    reasonCounts: metric.reasonCounts,
    reasonCode: metric.reasonCode,
  };
  for (const field of contract.payloadFields) {
    const value = metric[field];
    result[field] = field === 'tableUrl' && typeof value === 'string'
      ? value.replace(
          /\/push-evaluations\/[0-9a-f-]{36}\//i,
          '/push-evaluations/{runId}/',
        )
      : value;
  }
  return result;
}

function requireMetric(
  dashboard: DashboardResponse,
  metricKey: string,
): MetricResult {
  const metric = dashboard.metrics.find(
    candidate => candidate.metricKey === metricKey,
  );
  if (!metric) throw new Error(`Dashboard is missing metric ${metricKey}`);
  return metric;
}

function observeDiagnostics(page: Page): string[] {
  const diagnostics: string[] = [];
  let authenticated = false;
  page.on('console', message => {
    if (message.type() !== 'error' && message.type() !== 'warning') return;
    if (message.text().startsWith('Failed to load resource:')) return;
    diagnostics.push(`[console:${message.type()}] ${message.text()}`);
  });
  page.on('pageerror', error => {
    diagnostics.push(`[pageerror] ${error.message}`);
  });
  page.on('requestfailed', request => {
    if (request.failure()?.errorText === 'net::ERR_ABORTED') return;
    diagnostics.push(
      `[requestfailed] ${request.method()} ${request.url()} `
      + `${request.failure()?.errorText ?? ''}`,
    );
  });
  page.on('response', response => {
    const url = new URL(response.url());
    if (
      !authenticated
      && response.status() === 200
      && url.pathname === '/api/v1/auth/login'
    ) {
      authenticated = true;
    }
    const anonymousProbe = !authenticated
      && response.status() === 401
      && url.pathname === '/api/v1/auth/me';
    if (response.status() >= 400 && !anonymousProbe) {
      diagnostics.push(
        `[http:${response.status()}] `
        + `${response.request().method()} ${url.pathname}`,
      );
    }
  });
  return diagnostics;
}

function isDashboardResponse(response: Response, runId: string): boolean {
  return response.status() === 200
    && response.request().method() === 'GET'
    && new URL(response.url()).pathname ===
      `/api/v1/push-evaluations/${runId}/dashboard`;
}

function isRowsResponse(response: Response, runId: string): boolean {
  return response.status() === 200
    && response.request().method() === 'GET'
    && new URL(response.url()).pathname ===
      `/api/v1/push-evaluations/${runId}/rows`;
}

const dashboardRequestCounts = new WeakMap<Page, number>();

function dashboardRequests(page: Page): number {
  if (!dashboardRequestCounts.has(page)) {
    dashboardRequestCounts.set(page, 0);
    page.on('request', request => {
      if (/\/api\/v1\/push-evaluations\/[0-9a-f-]{36}\/dashboard$/i
        .test(new URL(request.url()).pathname)) {
        dashboardRequestCounts.set(
          page,
          (dashboardRequestCounts.get(page) ?? 0) + 1,
        );
      }
    });
  }
  return dashboardRequestCounts.get(page) ?? 0;
}

function assertPrivacySafe(value: string, forbiddenValues: string[]) {
  for (const forbidden of forbiddenValues) {
    expect(value).not.toContain(forbidden);
  }
}

function evidenceSummary(
  evidence: DashboardEvidence | null,
): Record<string, unknown> | null {
  if (!evidence) return null;
  return {
    etag: evidence.etag,
    snapshotTokenHash: sha256(evidence.dashboard.snapshotToken),
    runId: evidence.dashboard.runId,
    runDecisionVersion: evidence.dashboard.runDecisionVersion,
    reviewCutoff: evidence.dashboard.reviewCutoff,
    dataWatermark: evidence.dashboard.dataWatermark,
    configFingerprint: evidence.dashboard.configFingerprint,
    filtersFingerprint: evidence.dashboard.filtersFingerprint,
    registeredMetricCount: evidence.dashboard.registeredMetricCount,
    filteredPopulation: evidence.dashboard.filteredPopulation,
  };
}

function sha256(value: string | Buffer): string {
  return createHash('sha256').update(value).digest('hex');
}
