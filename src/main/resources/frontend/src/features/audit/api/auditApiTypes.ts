export interface AuditPrincipal {
  type: string;
  id: string;
  displaySnapshot?: string | null;
}

export interface AuditTarget {
  type: string;
  id: string;
  displaySnapshot?: string | null;
}

export interface AuditResourceScope {
  type: string;
  id: string;
  tenantId?: string | null;
  projectId?: string | null;
}

export interface AuditCorrelation {
  requestId?: string | null;
  correlationId?: string | null;
  causationEventId?: string | null;
  traceId?: string | null;
  sessionId?: string | null;
  taskId?: string | null;
  runId?: string | null;
  executionId?: string | null;
  workspaceId?: string | null;
  toolCallId?: string | null;
  parentRunId?: string | null;
}

export interface AuditSource {
  system: string;
  recordType: string;
  recordId: string;
  sequence: number;
  provenance: string;
}

export interface AuditEventListItem {
  eventId: string;
  eventType: string;
  schemaVersion: number;
  category: string;
  occurredAt: string;
  observedAt: string;
  recordedAt: string;
  environment: string;
  action: string;
  outcome: string;
  severity: string;
  summaryCode: string;
  reasonCode?: string | null;
  diagnosticRef?: string | null;
  actor?: AuditPrincipal | null;
  initiator?: AuditPrincipal | null;
  parentActor?: AuditPrincipal | null;
  target?: AuditTarget | null;
  scope: AuditResourceScope;
  correlation: AuditCorrelation;
  source: AuditSource;
  dataClassification: string;
  redactionStatus: string;
  retentionClass: string;
}

export interface AuditEventDetail {
  event: AuditEventListItem;
  changes?: unknown;
  metadata?: unknown;
  restrictedFieldsOmitted: boolean;
  targetLink?: {
    kind: string;
    label: string;
    href: string;
  } | null;
}

export interface AuditRelatedEvent {
  event: AuditEventListItem;
  relation: string;
}

export interface AuditRelatedEvents {
  items: AuditRelatedEvent[];
}

export interface AuditNewEventsProbe {
  hasNewEvents: boolean;
  newestRecordedAt?: string | null;
  checkedAt: string;
}

export interface AuditSourceHealth {
  source: string;
  status: string;
  lagSeconds: number;
}

export interface AuditAppliedFilters {
  from: string;
  to: string;
  categories: string[];
  eventTypes: string[];
  outcomes: string[];
  severities: string[];
  projectId?: string | null;
}

export interface AuditEventPage {
  items: AuditEventListItem[];
  nextCursor?: string | null;
  hasMore: boolean;
  snapshotAt: string;
  sourceHealth: AuditSourceHealth[];
  appliedFilters: AuditAppliedFilters;
}

export interface AuditEventType {
  eventType: string;
  schemaVersion: number;
  category: string;
  severity: string;
  summaryCode: string;
  dataClassification: string;
  retentionClass: string;
}

export interface AuditCapabilities {
  uiEnabled: boolean;
  view: boolean;
  viewSensitive: boolean;
  export: boolean;
  administer: boolean;
  instanceScopeOnly: boolean;
  maxPageSize: number;
  maxRangeDays: number;
}

export type AuditExportFormat = 'CSV' | 'JSON';
export type AuditExportStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'CANCELLED' | 'EXPIRED' | 'DOWNLOADED';

export interface AuditExportCreated {
  jobId: string;
  status: AuditExportStatus;
  downloadToken: string;
  snapshotAt: string;
  expiresAt: string;
}

export interface AuditExportJobStatus {
  jobId: string;
  status: AuditExportStatus;
  format: AuditExportFormat;
  snapshotAt: string;
  rowCount: number;
  byteCount: number;
  failureCode?: string | null;
  downloadUrl?: string | null;
  createdAt: string;
  completedAt?: string | null;
  expiresAt: string;
}

export interface AuditExportDownload {
  blob: Blob;
  filename: string;
}

export interface AuditListFilters {
  from?: string;
  to?: string;
  categories?: string[];
  eventTypes?: string[];
  outcomes?: string[];
  severities?: string[];
  projectId?: string;
  requestId?: string;
  correlationId?: string;
  traceId?: string;
  sessionId?: string;
  taskId?: string;
  runId?: string;
  executionId?: string;
}
