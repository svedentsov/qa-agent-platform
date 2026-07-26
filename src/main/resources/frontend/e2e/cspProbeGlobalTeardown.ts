interface LegacyCspReport {
  'blocked-uri'?: string;
  'document-uri'?: string;
  'effective-directive'?: string;
  'line-number'?: number;
  'script-sample'?: string;
  'source-file'?: string;
}

interface LegacyCspReportEnvelope {
  'csp-report'?: LegacyCspReport;
}

const port = Number(process.env.PLAYWRIGHT_PORT || 4175);

export default async function verifyCspReports(): Promise<void> {
  const response = await fetch(`http://127.0.0.1:${port}/__qa/csp-reports`);
  if (!response.ok) {
    throw new Error(`Unable to read CSP probe reports: HTTP ${response.status}`);
  }

  const envelopes = await response.json() as LegacyCspReportEnvelope[];
  const inlineStyleViolations = envelopes
    .map((envelope) => envelope['csp-report'])
    .filter((report): report is LegacyCspReport => report?.['effective-directive'] === 'style-src-attr');

  if (inlineStyleViolations.length > 0) {
    const evidence = inlineStyleViolations.slice(0, 20).map((report) => ({
      blockedUri: report['blocked-uri'],
      documentUri: report['document-uri'],
      lineNumber: report['line-number'],
      sample: report['script-sample'],
      sourceFile: report['source-file'],
    }));
    throw new Error(
      `Strict style-src-attr probe found ${inlineStyleViolations.length} violation(s):\n`
      + JSON.stringify(evidence, null, 2),
    );
  }
}
