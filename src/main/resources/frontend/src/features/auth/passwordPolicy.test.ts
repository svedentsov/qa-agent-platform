import { describe, expect, it } from 'vitest';
import {
  PASSWORD_MAX_LENGTH,
  PASSWORD_INPUT_MAX_LENGTH,
  PASSWORD_MIN_LENGTH,
  passwordLengthError,
} from './passwordPolicy';

describe('password policy UI contract', () => {
  it('matches the 15 to 256 Unicode character server boundary', () => {
    expect(PASSWORD_MIN_LENGTH).toBe(15);
    expect(PASSWORD_MAX_LENGTH).toBe(256);
    expect(PASSWORD_INPUT_MAX_LENGTH).toBe(512);
    expect(passwordLengthError('длинная фраза для входа')).toBeNull();
    expect(passwordLengthError('😀'.repeat(15))).toBeNull();
    expect(passwordLengthError('a'.repeat(14))).toContain('15');
    expect(passwordLengthError('a'.repeat(257))).toContain('256');
    expect(passwordLengthError('😀'.repeat(256))).toBeNull();
    expect(passwordLengthError('😀'.repeat(257))).toContain('256');
  });
});
