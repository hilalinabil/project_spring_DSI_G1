import { describe, expect, it } from 'vitest';
import { groupCardNumber } from './format';
import { rolesOf } from './session.service';

describe('groupCardNumber', () => {
  it('groups digits in blocks of four and keeps at most 19 digits', () => {
    expect(groupCardNumber('4242424242424242')).toBe('4242 4242 4242 4242');
    expect(groupCardNumber('4242-4242 4242 4242 9999')).toBe('4242 4242 4242 4242 999');
  });

  it('returns an empty string when there are no digits', () => {
    expect(groupCardNumber('abc')).toBe('');
  });
});

describe('rolesOf', () => {
  it('keeps only TicketFlow realm roles', () => {
    const payload = { realm_access: { roles: ['CUSTOMER', 'offline_access', 'STAFF', 'ADMIN'] } };
    expect(rolesOf(payload)).toEqual(['CUSTOMER', 'STAFF', 'ADMIN']);
  });

  it('returns no roles when the claim is missing or malformed', () => {
    expect(rolesOf(null)).toEqual([]);
    expect(rolesOf({})).toEqual([]);
    expect(rolesOf({ realm_access: { roles: 'ADMIN' } })).toEqual([]);
  });
});
