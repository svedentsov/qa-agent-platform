import { describe, expect, it } from 'vitest';
import {
  parseAuditUrl,
  serializeAuditUrl,
  toAuditListFilters,
  type AuditUrlState,
} from './auditFilterQuery';

const state: AuditUrlState = {
  view: 'agents',
  from: '2026-07-15T10:00:00.000Z',
  to: '2026-07-16T10:00:00.000Z',
  categories: [],
  eventTypes: ['agent.run.failed'],
  outcomes: ['FAILURE'],
  severities: ['ERROR'],
  projectId: '550e8400-e29b-41d4-a716-446655440000',
  runId: '0d238070-1fd2-45d6-af55-fbda7ff59c29',
  eventId: 'f8200aa1-5a40-450a-bd3e-3aecec3adc85',
};

describe('auditFilterQuery', () => {
  it('round-trip сохраняет безопасные filters и выбранное событие без cursor', () => {
    const url = serializeAuditUrl(state);
    expect(url).not.toContain('cursor');
    expect(parseAuditUrl(new URL(url, 'http://localhost').search).state).toEqual(state);
  });

  it('не переносит PII/free-text/неизвестные параметры в shareable URL', () => {
    const parsed = parseAuditUrl('?q=ivan@example.test&actorName=Ivan&cursor=signed&event=not-a-uuid&category=BAD');
    expect(parsed.ignoredUnsafeParameters).toBe(true);
    expect(serializeAuditUrl(parsed.state)).toBe('/audit');
    expect(serializeAuditUrl({
      ...state,
      requestId: 'ivan@example.test?token=secret',
      projectId: 'customer@example.test',
      eventTypes: ['agent.run.failed', 'raw customer text'],
    })).not.toMatch(/ivan|customer|secret|raw/);
  });

  it('преобразует quick view в server-side filters, а не фильтрует строки клиента', () => {
    expect(toAuditListFilters({ ...state, view: 'security', eventTypes: [], outcomes: [], severities: [] }))
      .toEqual(expect.objectContaining({ categories: ['SECURITY_ACCESS'], outcomes: ['DENIED', 'FAILURE'] }));

    const userFilters = toAuditListFilters({ ...state, view: 'users', categories: [], eventTypes: [], outcomes: [] });
    expect(userFilters.categories).toEqual([]);
    expect(userFilters.eventTypes).toEqual(expect.arrayContaining([
      'access.bootstrap.completed',
      'access.user.profile_updated',
      'access.role.permissions_replaced',
    ]));
    expect(userFilters.eventTypes).not.toContain('auth.login.succeeded');
  });
});
