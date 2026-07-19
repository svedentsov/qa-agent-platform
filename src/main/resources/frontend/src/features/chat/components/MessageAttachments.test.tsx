import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { getAttachmentHref, MessageAttachments } from './MessageAttachments';

describe('MessageAttachments', () => {
    it('links knowledge attachments to the immutable attachment view in a new tab', () => {
        const attachment = {
            id: 'f11c2a89-4570-4c0c-bf88-f6839b73d25d',
            name: 'History source',
            type: 'KNOWLEDGE' as const,
        };

        render(<MessageAttachments attachments={[attachment]} />);

        const link = screen.getByRole('link', { name: 'History source' });
        expect(link.getAttribute('href')).toBe('/knowledge/f11c2a89-4570-4c0c-bf88-f6839b73d25d?view=attachment');
        expect(link.getAttribute('target')).toBe('_blank');
        expect(link.getAttribute('rel')).toContain('noopener');
        expect(link.getAttribute('rel')).toContain('noreferrer');
        expect(getAttachmentHref(attachment)).toBe('/knowledge/f11c2a89-4570-4c0c-bf88-f6839b73d25d?view=attachment');
    });

    it('links file attachments to the read-only file page in a new tab', () => {
        const attachment = {
            id: 'file-123',
            name: 'requirements.md',
            type: 'FILE' as const,
        };

        render(<MessageAttachments attachments={[attachment]} />);

        const link = screen.getByRole('link', { name: 'requirements.md' });
        expect(link.getAttribute('href')).toBe('/knowledge/files/file-123?view=attachment');
        expect(link.getAttribute('target')).toBe('_blank');
        expect(getAttachmentHref(attachment)).toBe('/knowledge/files/file-123?view=attachment');
    });
});
