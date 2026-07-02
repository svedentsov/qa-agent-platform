function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function parseIntegrationCustomParams(raw: string | null | undefined): Record<string, string> {
    try {
        const parsed: unknown = JSON.parse(raw || '{}');
        if (!isRecord(parsed)) {
            return {};
        }

        return Object.fromEntries(
            Object.entries(parsed).filter((entry): entry is [string, string] => typeof entry[1] === 'string')
        );
    } catch {
        return {};
    }
}

export function integrationErrorMessage(error: unknown): string {
    if (error instanceof Error) {
        return error.message;
    }
    if (isRecord(error) && typeof error.message === 'string') {
        return error.message;
    }
    return String(error);
}
