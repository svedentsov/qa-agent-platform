const port = Number(process.env.PLAYWRIGHT_PORT || 4175);

export default async function resetCspReports(): Promise<void> {
  const response = await fetch(`http://127.0.0.1:${port}/__qa/csp-reports`, {
    method: 'DELETE',
  });

  if (!response.ok) {
    throw new Error(`Unable to reset CSP probe reports: HTTP ${response.status}`);
  }
}
