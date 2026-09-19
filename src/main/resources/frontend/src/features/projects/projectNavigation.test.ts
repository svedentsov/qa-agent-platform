import {describe, expect, it} from 'vitest';
import {
  getProjectPath,
  isProjectId,
  parseProjectId,
  sanitizeProjectReturnTo,
} from './projectNavigation';

describe('project navigation', () => {
  it('does not throw or accept malformed encoded project ids', () => {
    expect(() => parseProjectId('/projects/%ZZ')).not.toThrow();
    expect(parseProjectId('/projects/%ZZ')).toBeNull();
  });

  it('accepts canonical UUIDs without restricting the version nibble', () => {
    expect(isProjectId('018f2b58-0c7b-7abc-8def-0123456789ab')).toBe(true);
    expect(isProjectId('0190abcd-1234-8abc-9def-0123456789ab')).toBe(true);
    expect(parseProjectId('/projects/0190abcd-1234-8abc-9def-0123456789ab')).toBe(
      '0190abcd-1234-8abc-9def-0123456789ab',
    );
  });

  it('keeps only the catalog route and its known filter query', () => {
    expect(sanitizeProjectReturnTo('/projects?status=ARCHIVED&q=gateway&sort=name&direction=asc&page=2&limit=50'))
      .toBe('/projects?status=ARCHIVED&q=gateway&sort=name&direction=asc&page=2&limit=50');
    expect(sanitizeProjectReturnTo('https://example.test/projects?q=gateway')).toBe('/projects');
    expect(sanitizeProjectReturnTo('/issues/projects/abc')).toBe('/projects');
    expect(sanitizeProjectReturnTo('/projects-evil?q=gateway')).toBe('/projects');
    expect(sanitizeProjectReturnTo('/projects?q=gateway#external')).toBe('/projects');
    expect(sanitizeProjectReturnTo('/projects?redirect=https://example.test')).toBe('/projects');
  });

  it('sanitizes returnTo before embedding it in a detail URL', () => {
    expect(getProjectPath('0190abcd-1234-8abc-9def-0123456789ab', '/issues'))
      .toBe('/projects/0190abcd-1234-8abc-9def-0123456789ab');
    expect(getProjectPath('0190abcd-1234-8abc-9def-0123456789ab', '/projects?status=ARCHIVED'))
      .toBe('/projects/0190abcd-1234-8abc-9def-0123456789ab?returnTo=%2Fprojects%3Fstatus%3DARCHIVED');
  });
});
