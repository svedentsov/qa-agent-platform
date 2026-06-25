import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { getAttachmentHref, MessageAttachments } from './MessageAttachments';

describe('MessageAttachments', () => {
    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('links knowledge attachments to the read-only knowledge page in a new tab', () => {
        const openSpy = vi.spyOn(window, 'open').mockImplementation(() => null);
        const attachment = {
            id: 'f11c2a89-4570-4c0c-bf88-f6839b73d25d',
            name: 'History source',
            type: 'KNOWLEDGE' as const,
        };

        render(<MessageAttachments attachments={[attachment]} />);

        const link = screen.getByRole('link', { name: 'History source' });
        expect(link.getAttribute('href')).toBe('/knowledge/f11c2a89-4570-4c0c-bf88-f6839b73d25d');
        expect(link.getAttribute('target')).toBe('_blank');
        expect(link.getAttribute('rel')).toContain('noopener');
        expect(link.getAttribute('rel')).toContain('noreferrer');
        expect(getAttachmentHref(attachment)).toBe('/knowledge/f11c2a89-4570-4c0c-bf88-f6839b73d25d');

        fireEvent.click(link);

        expect(openSpy).toHaveBeenCalledWith(
            '/knowledge/f11c2a89-4570-4c0c-bf88-f6839b73d25d',
            '_blank'
        );
    });

    it('links file attachments to the read-only file page in a new tab', () => {
        const attachment = {
            id: 'file-123',
            name: 'requirements.md',
            type: 'FILE' as const,
        };

        render(<MessageAttachments attachments={[attachment]} />);

        const link = screen.getByRole('link', { name: 'requirements.md' });
        expect(link.getAttribute('href')).toBe('/knowledge/files/file-123');
        expect(link.getAttribute('target')).toBe('_blank');
        expect(getAttachmentHref(attachment)).toBe('/knowledge/files/file-123');
    });
});
