import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from './api';

describe('multipart API errors', () => {
    afterEach(() => {
        vi.unstubAllGlobals();
    });

    it('preserves a safe backend detail for a 400 upload response', async () => {
        const detail = 'Тип файла не поддерживается';
        const fetchMock = vi.fn().mockResolvedValue({
            ok: false,
            status: 400,
            text: vi.fn().mockResolvedValue(JSON.stringify({ detail })),
        });
        vi.stubGlobal('fetch', fetchMock);

        await expect(api.uploadFile(new File(['payload'], 'unsupported.exe'))).rejects.toMatchObject({
            name: 'ApiError',
            status: 400,
            message: detail,
            responseBody: { detail },
        });
    });
});
